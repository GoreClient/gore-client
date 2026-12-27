package dev.goreclient.port1710.gui;

import gg.gore.menu.GoreTitle;
import gg.gore.menu.Iron;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.texture.Texture;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.resource.skin.SkinManager;
import net.minecraft.client.resource.Identifier;

/** Skins as plain textures for the menus. Look them up before the menu draws: the game remembers what it bound last. */
final class Skins {
    int texture;
    final boolean tall=false,slim=false;

    static int id(Minecraft game,Identifier picture){
        if(picture==null)return 0;
        game.getTextureManager().bind(picture);
        Texture t=game.getTextureManager().get(picture);
        return t==null?0:t.getGlId();
    }
    private static Skins of(Minecraft game,Identifier picture){
        Skins s=new Skins();
        s.texture=id(game,picture);
        return s;
    }
    static Skins self(Minecraft game){
        if(game.player!=null)return of(game,game.player.getSkinTextureLocation());
        GoreTitle.updateFace(game);
        return of(game,GoreTitle.face());
    }
    static Skins named(Minecraft game,String name){
        if(game.player!=null&&name.equals(game.player.getGameProfile().getName()))return self(game);
        // Only players that are near have a skin here. The others keep the plain one.
        if(game.world!=null)for(Object one:game.world.players)
            if(one instanceof ClientPlayerEntity&&name.equals(((ClientPlayerEntity)one).getGameProfile().getName()))
                return of(game,((ClientPlayerEntity)one).getSkinTextureLocation());
        return of(game,SkinManager.STEVE_LOCATION);
    }
    void face(float x,float y,float size){
        if(texture==0)return;
        float h=tall?64:32;
        Iron.image(texture,x,y,size,size,8/64f,8/h,16/64f,16/h,true);
        Iron.image(texture,x,y,size,size,40/64f,8/h,48/64f,16/h,true);
    }
}
