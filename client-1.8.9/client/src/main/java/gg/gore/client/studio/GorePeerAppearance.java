package gg.gore.client.studio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;

/** Existing locally pinned relay grants plus opt-in HTTPS lookups, never direct peer claims. */
public final class GorePeerAppearance {
    private static volatile GorePeerProofSession relay;

    private GorePeerAppearance() {}

    // For a future same-server integration. Never construct a relay from a key supplied by the peer.
    // On the client thread, opt-out, disconnect and world change must detach even if nothing is rendering.
    static synchronized void attachAfterLocalConsent(GorePeerProofSession newRelay) {
        if (newRelay == null || newRelay == relay) return;
        detach();
        relay = newRelay;
    }

    static synchronized void detach() {
        GorePeerProofSession previous = relay;
        relay = null;
        if (previous != null) previous.close();
    }

    private static synchronized void detachIfCurrent(GorePeerProofSession expected) {
        if (relay == expected) detach();
    }

    /** Called only from the solid pass of an existing vanilla player nameplate. */
    public static void drawBadge(Entity subject, int x, int y) {
        if (showsBadge(subject)) paintBadge(x, y);
    }
    public static void paintBadge(int x, int y) { drawNameBadge(Minecraft.getInstance(), x, y); }
    public static boolean showsBadge(Entity subject) {
        if(!GoreCloudCosmetics.viewing())return false;
        if(StudioConfig.Mod.NAMETAGS.enabled&&StudioConfig.Mod.NAMETAGS.get(10)==0)return false;
        if (!(subject instanceof PlayerEntity) || subject.isInvisible() || subject.isSneaking()) return false;
        Minecraft game=Minecraft.getInstance();
        if (game.player==null||game.world==null||subject.world!=game.world
                ||subject.isInvisibleTo(game.player)) return false;
        // The local player is deliberately absent from peer lookups. This only
        // previews our own mark in the already-visible F5 solid name pass.
        if(subject==game.player){
            StudioConfig.Mod tags=StudioConfig.Mod.NAMETAGS;
            return tags.enabled&&tags.get(9)!=0
                    &&game.getCamera()==subject&&game.options.perspective!=0
                    &&Minecraft.isDisplayGui()&&!game.options.hideGui
                    &&!game.player.isSpectator()&&subject.rider==null;
        }
        GorePeerProofSession current=relay;
        boolean show=GoreCloudCosmetics.badge(game,subject.getUuid());
        if(current!=null){
            if(!current.matches(game.getNetworkHandler(),game.world,game.player.getUuid()))detachIfCurrent(current);
            else {
                int look=current.look(game.getNetworkHandler(),game.world,subject.getNetworkId(),subject,
                        System.currentTimeMillis(),System.nanoTime());
                show|=current==relay&&GorePeerProofSession.hasBadge(look);
            }
        }
        // No line of sight test: glass would hide the mark while the name still shows. Depth hides it behind walls.
        return show && game.getCamera() instanceof LivingEntity;
    }

    private static void drawNameBadge(Minecraft game,int x,int y) {
        if (!GL11.glIsEnabled(GL11.GL_DEPTH_TEST)) return;
        int size=StudioConfig.Mod.NAMETAGS.enabled ? StudioConfig.Mod.NAMETAGS.get(1) : 12;
        int pad=StudioConfig.Mod.NAMETAGS.enabled?StudioConfig.Mod.NAMETAGS.get(6):1;
        drawLogo(game,x-size-pad-1,y+4-size/2,size,true);
    }

    public static void drawTabBadge(Minecraft game,PlayerInfo subject,int x,int y) {
        if(GoreCloudCosmetics.badge(game,subject))
            drawLogo(game,x,y,8,false);
    }

    private static void drawLogo(Minecraft game, int x, int y, int size, boolean world) {
        // A prior layer can leave the lightmap selected. Bind the badge on the
        // colour unit and restore the original unit even if the texture is absent.
        int active=GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        try {
            if(active!=GL13.GL_TEXTURE0)GlStateManager.activeTexture(GL13.GL_TEXTURE0);
            drawBoundLogo(game,x,y,size,world);
        } finally {
            if(active!=GL13.GL_TEXTURE0)GlStateManager.activeTexture(active);
        }
    }

    /** The logo read straight from our own jar. It needs no resource loader, so it can not turn into the missing texture. */
    public static Identifier logo(Minecraft game) { return GoreBundledTexture.BADGE.texture(game); }

    private static void drawBoundLogo(Minecraft game, int x, int y, int size, boolean world) {
        Identifier logo=GoreBundledTexture.BADGE.texture(game);
        if(logo==null)return;
        int previous = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        // Bind via Minecraft to keep its cache accurate. Only temporary raw state is pushed;
        // depth testing stays as it is. In the world the mark is as solid as the letters: what is drawn
        // later (glass, water) must neither cover it from behind nor be cut out around its clear corners.
        try {
            game.getTextureManager().bind(logo);
            GL11.glPushAttrib(GL11.GL_TEXTURE_BIT | GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT
                    | GL11.GL_CURRENT_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            try {
                if(world){   // always fully lit: the light of the place would turn the mark black at night
                    GL13.glActiveTexture(GL13.GL_TEXTURE1);GL11.glDisable(GL11.GL_TEXTURE_2D);GL13.glActiveTexture(GL13.GL_TEXTURE0);
                }
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
                if(world){GL11.glEnable(GL11.GL_ALPHA_TEST);GL11.glAlphaFunc(GL11.GL_GREATER,.1f);}
                else GL11.glDisable(GL11.GL_ALPHA_TEST);
                GL11.glEnable(GL11.GL_BLEND);
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
                GL11.glDepthMask(world);
                GL11.glColor4f(1, 1, 1, 1);
                gg.gore.client.performance.WorldShade.sync();
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glTexCoord2f(0, 1); GL11.glVertex2i(x, y + size);
                GL11.glTexCoord2f(1, 1); GL11.glVertex2i(x + size, y + size);
                GL11.glTexCoord2f(1, 0); GL11.glVertex2i(x + size, y);
                GL11.glTexCoord2f(0, 0); GL11.glVertex2i(x, y);
                GL11.glEnd();
            } finally {
                GL11.glPopAttrib();
                gg.gore.client.performance.WorldShade.sync();
            }
        } finally {
            GlStateManager.bindTexture(previous);
        }
    }
}
