package gg.gore.client.performance.p05;

import com.google.common.collect.Ordering;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.scoreboard.team.Team;
import net.minecraft.world.WorldSettings.GameMode;

/** Retain the original comparator's stable sort only while every input key is unchanged. */
public final class TabOrderCache {
    private static final int LIMIT = 256;
    private final PlayerInfo[] players = new PlayerInfo[LIMIT];
    private final String[] teams = new String[LIMIT], names = new String[LIMIT];
    private final boolean[] spectators = new boolean[LIMIT];
    private final ArrayList<PlayerInfo> scratch = new ArrayList<>(LIMIT);
    private int size;
    private List<PlayerInfo> sorted;

    public List<PlayerInfo> get(Ordering<PlayerInfo> comparator, Iterable<PlayerInfo> input) {
        return get(comparator, input, p -> p.getClass() == PlayerInfo.class, PlayerInfo::getTeam);
    }

    // The test can supply a team resolver without constructing a Minecraft singleton.
    public List<PlayerInfo> get(Ordering<PlayerInfo> comparator, Iterable<PlayerInfo> input,
            Predicate<PlayerInfo> eligible, Function<PlayerInfo,Team> teamOf) {
        boolean unchanged = sorted != null;
        scratch.clear();
        for (PlayerInfo p : input) {
            int i = scratch.size();
            if (i == LIMIT || p == null || !eligible.test(p)) {
                clear();
                return comparator.sortedCopy(input);
            }
            Team team = teamOf.apply(p);
            String teamName = team == null ? "" : team.getName();
            String name = p.getProfile().getName();
            boolean spectator = p.getGameMode() == GameMode.SPECTATOR;
            if (i >= size || players[i] != p || !Objects.equals(teams[i], teamName)
                    || !Objects.equals(names[i], name) || spectators[i] != spectator) unchanged = false;
            players[i] = p;
            teams[i] = teamName;
            names[i] = name;
            spectators[i] = spectator;
            scratch.add(p);
        }
        int n = scratch.size();
        if (n != size) unchanged = false;
        for (int i = n; i < size; i++) {
            players[i] = null; teams[i] = null; names[i] = null;
        }
        size = n;
        if (!unchanged) sorted = Collections.unmodifiableList(comparator.sortedCopy(scratch));
        scratch.clear();
        return sorted;
    }

    public void clear() {
        if (size == 0 && sorted == null && scratch.isEmpty()) return;
        // Clear the entire fixed array: fallback can occur in the middle of a new larger list.
        java.util.Arrays.fill(players, null);
        java.util.Arrays.fill(teams, null);
        java.util.Arrays.fill(names, null);
        scratch.clear();
        sorted = null;
        size = 0;
    }
}
