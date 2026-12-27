package gg.gore.client.studio;

import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.UseAction;

/** Picks the "Item positions" settings group for a held item. */
public final class ItemPoses {
    public static int poseIndex(ItemStack stack) {
        if(stack==null||!Mod.ITEM_POSE.enabled)return -1;
        UseAction action=stack.getUseAction();
        int group=action==UseAction.BLOCK?0:action==UseAction.BOW?1:stack.getItem()==Items.FISHING_ROD?2:
            (action==UseAction.EAT||action==UseAction.DRINK)?3:4;
        return group*StudioConfig.POSE_STRIDE;
    }

    private ItemPoses() {}
}
