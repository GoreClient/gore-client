package dev.goreclient.port1710.hud;

import dev.goreclient.port1710.hud.HudOptions.Control;
import static dev.goreclient.port1710.hud.HudOptions.Control.*;
import java.util.LinkedHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** Profile-local item references. No NBT, inventory slots or stack objects are saved. */
public final class PinnedItems {
    private static final Control[] PINS={PIN_1,PIN_2,PIN_3,PIN_4,PIN_5};
    private PinnedItems(){}

    public static boolean slot(Control c){
        return c.ordinal()>=PIN_1.ordinal()&&c.ordinal()<=PIN_5.ordinal();
    }
    public static int key(ItemStack stack){
        if(stack==null||stack.size<=0)return 0;
        int id=Item.getId(stack.getItem());
        if(id<=0||id>32767)return 0;
        // Tool wear changes every use and must not break a pin.
        return id<<16|(stack.isDamageable()?0:stack.getDamage()&65535);
    }
    private static boolean same(HudOptions o,int a,int b){
        return o.on(VARIANTS)?a==b:(a>>>16)==(b>>>16);
    }
    public static boolean taken(HudOptions o,Control target,int value){
        for(Control pin:PINS)if(pin!=target&&same(o,o.get(pin),value))return true;
        return false;
    }
    static boolean active(HudOptions o){
        for(Control pin:PINS)if(o.get(pin)!=0)return true;
        return false;
    }
    public static int next(Minecraft game,HudOptions o,Control target){
        if(game.player==null)return 0;
        int current=o.get(target);
        LinkedHashSet<Integer> choices=new LinkedHashSet<>();
        for(int i=0;i<(o.on(ONLY_HOTBAR)?9:36);i++){
            int k=key(game.player.inventory.getItem(i));
            if(k!=0&&!taken(o,target,k))choices.add(o.on(VARIANTS)?k:k&0xffff0000);
        }
        boolean next=false;
        for(int k:choices){
            if(next)return k;
            next=same(o,k,current);
        }
        for(int k:choices)if(!same(o,k,current))return k;
        return 0;
    }
    public static String name(int key){
        Item item=Item.byId(key>>>16);
        if(item==null)return "Unknown item";
        return HudOverlay.compactName(new ItemStack(item,1,key&65535).getHoverName());
    }
    static String counts(Minecraft game,HudOptions o,int slots){
        StringBuilder result=new StringBuilder();
        for(int i=0;i<PINS.length;i++){
            int k=o.get(PINS[i]);
            if(k==0)continue;
            boolean duplicate=false;
            for(int n=0;n<i;n++)if(same(o,o.get(PINS[n]),k))duplicate=true;
            if(duplicate)continue;
            int count=0;
            for(int slot=0;slot<slots;slot++){
                ItemStack item=game.player.inventory.getItem(slot);
                if(item!=null&&same(o,k,key(item)))count+=item.size;
            }
            if(count==0&&o.on(HIDE_EMPTY))continue;
            if(result.length()>0)result.append(o.on(STACK)?"\n":"   ");
            if(o.on(ITEM_NAME))result.append(name(k)).append("  ");
            result.append(count);
        }
        return result.toString();
    }
}
