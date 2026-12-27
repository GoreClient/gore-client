package gg.gore.client.performance.p06.beacon;

import gg.gore.client.performance.p05.P05StackGuard;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.client.render.block.entity.BeaconRenderer;
import net.minecraft.client.render.vertex.BufferBuilder;

/** Resolve both transformed owners before the first render, without initializing them. */
public final class BeaconShellPreflight implements PreLaunchEntrypoint {
    @Override public void onPreLaunch(){
        if(!BeaconShellGuard.preflight())return;
        try{
            BufferBuilder.class.getDeclaredMethods();
            BeaconRenderer.class.getDeclaredMethods();
            BeaconShellGuard.startupVerified(P05StackGuard.allowed());
        }catch(RuntimeException|LinkageError e){
            BeaconShellGuard.startupVerified(false);
        }
    }
}
