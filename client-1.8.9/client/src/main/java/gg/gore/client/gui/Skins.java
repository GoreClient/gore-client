package gg.gore.client.gui;

import gg.gore.menu.GoreTitle;
import gg.gore.menu.Iron;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.texture.Texture;
import net.minecraft.client.resource.skin.DefaultSkinUtils;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.resource.Identifier;

/** Skins as plain textures for the menus. Look them up before the menu draws: the game remembers what it bound last. */
final class Skins {
    int texture;
    boolean tall=true,slim;

    static int id(Minecraft game,Identifier picture){
        if(picture==null)return 0;
        game.getTextureManager().bind(picture);
        Texture t=game.getTextureManager().get(picture);
        return t==null?0:t.getGlId();
    }
    private static Skins of(Minecraft game,Identifier picture,String model){
        Skins s=new Skins();
        s.texture=id(game,picture);s.slim="slim".equals(model);
        return s;
    }
    static Skins self(Minecraft game){
        if(game.player!=null)return of(game,game.player.getSkinTextureLocation(),game.player.getModelType());
        GoreTitle.updateFace(game);
        return of(game,GoreTitle.face(),GoreTitle.slim()?"slim":"");
    }
    static Skins named(Minecraft game,String name){
        if(game.player!=null&&name.equals(game.player.getName()))return self(game);
        PlayerInfo row=game.getNetworkHandler()==null?null:game.getNetworkHandler().getOnlinePlayer(name);
        if(row!=null)return of(game,row.getSkinTexture(),row.getModelType());
        return of(game,DefaultSkinUtils.getDefaultSkin(),"");
    }
    void face(float x,float y,float size){
        if(texture==0)return;
        float h=tall?64:32;
        Iron.image(texture,x,y,size,size,8/64f,8/h,16/64f,16/h,true);
        Iron.image(texture,x,y,size,size,40/64f,8/h,48/64f,16/h,true);
    }
}
