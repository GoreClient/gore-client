package dev.goreclient.port1710.studio;

/** Main-thread, local-only HUD state. A blocked or rebound key must first be released. */
final class HudVisibility {
    private final Latch chat=new Latch(), sidebar=new Latch();
    private Object world;

    void sample(Object currentWorld,boolean playable,int chatKey,boolean chatDown,
                int boardKey,boolean boardDown){
        boolean reset=world!=currentWorld;
        world=chatKey!=0||boardKey!=0?currentWorld:null;
        chat.sample(playable&&currentWorld!=null,reset,chatKey,chatDown);
        sidebar.sample(playable&&currentWorld!=null,reset,boardKey,boardDown);
    }

    // Menus can take and return focus between two client ticks.
    void suspend(){chat.armed=false;sidebar.armed=false;}

    boolean showChat(boolean typing){return typing||!chat.hidden;}
    boolean showSidebar(){return !sidebar.hidden;}

    private static final class Latch {
        private int key;
        private boolean armed,hidden;

        void sample(boolean active,boolean reset,int newKey,boolean held){
            if(newKey==0){key=0;armed=hidden=false;return;}
            if(key!=newKey||!active||reset){
                key=newKey;
                armed=active&&!held;
                return;
            }
            if(!held){armed=true;return;}
            if(armed){armed=false;hidden=!hidden;}
        }
    }
}
