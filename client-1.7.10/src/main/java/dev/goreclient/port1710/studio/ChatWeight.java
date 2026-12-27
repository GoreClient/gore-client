package dev.goreclient.port1710.studio;

import net.minecraft.client.gui.ChatMessage;
import net.minecraft.text.Text;

/** Cost estimate for vanilla components; never rewrites, reactivates or stores an action. */
public final class ChatWeight {
    private ChatWeight(){}

    public static int units(ChatMessage line){
        int weight=0;
        // 1.7.10 exposes a raw Iterable; 1.8.9 exposes Iterable<Text>.
        for(Object part:line.getText()){
            if(!(part instanceof Text))return ChatScrollback.TEXT_BUDGET+1;
            String content=((Text)part).getContent();
            weight=ChatScrollback.count(weight,content==null?0:content.length());
            if(weight>ChatScrollback.TEXT_BUDGET)break;
        }
        return weight;
    }
}
