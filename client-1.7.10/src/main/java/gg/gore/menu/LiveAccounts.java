package gg.gore.menu;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Session;
import net.minecraft.client.gui.screen.menu.TitleScreen;

/** The launcher owns sign-in and refresh. Only Minecraft's active session enters the game. */
public final class LiveAccounts {
    private LiveAccounts() {}
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Gore accounts");
        thread.setDaemon(true);
        return thread;
    });
    private static final class Pipe {
        static final BufferedReader input = new BufferedReader(new InputStreamReader(
            new FileInputStream(FileDescriptor.in), StandardCharsets.UTF_8));
        static final OutputStream output = new FileOutputStream(FileDescriptor.out);
        static String nonce;
    }
    public static final class Profile {
        public final String id, name;
        Profile(String id, String name) { this.id=id; this.name=name; }
    }
    public static volatile Profile[] saved = new Profile[0];
    public static volatile boolean available = Boolean.getBoolean("gore.liveAccounts");
    public static volatile String message = "";
    private static volatile boolean busy;
    private static volatile Session pending;
    private static Session requestedBy;
    private static long nextCheck;
    private static volatile boolean signedOut;
    private static boolean changing;

    /** A screen of the main menu that may switch the account. */
    public interface Switching {}
    private static boolean atHome(Minecraft game) {
        return game.screen instanceof TitleScreen || game.screen instanceof Switching;
    }
    public static boolean busy() { return busy; }
    public static void list(Minecraft game) { request(game, "list"); }
    /** The launcher opens Microsoft's sign-in in a window of its own. A full screen game would cover it. */
    public static void add(Minecraft game) {
        if (!available || busy || game.world != null || !atHome(game)) return;
        if (game.isFullscreen()) game.toggleFullscreen();
        request(game, "add");
    }
    public static void select(Minecraft game, Profile profile) { request(game, "switch "+profile.id); }

    private static void request(Minecraft game, String operation) {
        if (!available || busy) return;
        Session current = game.getSession();
        changing = operation.startsWith("switch ") || operation.equals("add");
        if (changing && (game.world != null || !atHome(game))) return;
        requestedBy = current;
        busy = true;
        if (changing) message = operation.equals("add") ? "Sign in with Microsoft in the window that opened" : "Switching account...";
        IO.execute(() -> {
            boolean queued = false;
            try {
                if (Pipe.nonce == null) {
                    Pipe.nonce = Pipe.input.readLine();
                    if (Pipe.nonce == null || !Pipe.nonce.matches("[0-9a-f]{32}")) throw new IOException();
                }
                String frame = "\nGORE-PLAY-"+Pipe.nonce+" "+operation+"\n";
                Pipe.output.write(frame.getBytes(StandardCharsets.US_ASCII));
                Pipe.output.flush();
                String reply = Pipe.input.readLine();
                if (reply == null || reply.length()>32768) throw new IOException();
                if (reply.startsWith("list ")) {
                    ArrayList<Profile> rows = new ArrayList<>();
                    for (JsonElement entry : new JsonParser().parse(reply.substring(5)).getAsJsonArray()) {
                        JsonObject row = entry.getAsJsonObject();
                        String id = row.get("id").getAsString(), name = row.get("name").getAsString();
                        if (id.matches("[0-9a-fA-F]{32}") && name.matches("[a-zA-Z0-9_]{1,16}"))
                            rows.add(new Profile(id,name));
                    }
                    saved = rows.toArray(new Profile[0]);
                    System.out.println("event=gore_account_list_ready");
                } else if (reply.startsWith("session ")) {
                    String[] parts = reply.split(" ",4);
                    if (parts.length!=4 || !parts[1].matches("[0-9a-fA-F]{32}") ||
                        !parts[2].matches("[A-Za-z0-9_]{1,16}") || parts[3].isEmpty()) throw new IOException();
                    if (!operation.equals("add") && !operation.endsWith(" "+parts[1].toLowerCase(java.util.Locale.ROOT)))
                        throw new IOException();
                    Session updated = new Session(parts[2],parts[1],parts[3],"mojang");
                    queued = true;
                    pending = updated;
                } else if (reply.equals("current")) {
                    message="";
                } else if (reply.equals("signin")) {
                    signedOut|=!changing; // only the account that is playing now stops asking
                    message="This sign-in has run out. Press Add account";
                } else {
                    message=changing ? (operation.equals("add") ? "No account was added" : "That account needs a new sign-in. Press Add account") : "Account unavailable. Retrying...";
                }
            } catch (IOException | RuntimeException failure) {
                available=false;
                message="Open Accounts in the launcher";
            } finally {
                if (!queued) busy=false;
            }
        });
    }

    // Called from Minecraft.tick. Never switch identities inside a world or during a join.
    public static Session tick(Minecraft game) {
        if (game.world!=null) GoreTitle.leave(); // the menu's pictures cost nothing while playing
        Session current=game.getSession();
        if (current==null || !available) return null;
        Session next=pending;
        if (next!=null) {
            pending=null;
            busy=false;
            if (requestedBy!=current || (changing && (game.world!=null || !atHome(game)))) {
                message="Return to the menu and select again";
                return null;
            }
            signedOut=false;
            message="";
            nextCheck=System.nanoTime()+60_000_000_000L;
            if (current.getAccessToken().equals(next.getAccessToken()) &&
                next.getProfile().getId().equals(current.getProfile().getId())) return null;
            return next;
        }
        long now=System.nanoTime();
        if (!busy && !signedOut && current.getProfile().getId()!=null && (nextCheck==0 || now-nextCheck>=0)) {
            nextCheck=now+60_000_000_000L;
            request(game,"renew "+current.getProfile().getId().toString().replace("-",""));
        }
        return null;
    }
}
