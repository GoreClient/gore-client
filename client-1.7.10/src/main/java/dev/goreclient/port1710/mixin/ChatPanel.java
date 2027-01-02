package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioInput;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.StudioConfig;
import dev.goreclient.port1710.studio.ChatScrollback;
import dev.goreclient.port1710.studio.ChatWeight;
import net.minecraft.client.gui.chat.ChatGui;
import dev.goreclient.port1710.gui.ChatHistoryScreen;
import net.minecraft.client.gui.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import dev.goreclient.port1710.studio.ChatRule;
import org.spongepowered.asm.mixin.Final;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(ChatGui.class)
abstract class ChatPanel implements ChatHistoryScreen.Source {
    @Shadow @Final private List<ChatMessage> messages;
    @Shadow public abstract boolean isChatFocused();

    // The vanilla body still enforces Chat Visibility and normal focused history.
    @Inject(method="render(I)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore$showClosedChat(int ticks,CallbackInfo ci){
        gore$endExtendedMode(); // Always release extended history, even while hidden.
        if(StudioInput.hideChatHud()&&!isChatFocused())ci.cancel();
    }

    @Shadow @Final private List<ChatMessage> trimmedMessages;
    @Shadow public abstract void scroll(int delta);
    @Unique private ChatScrollback<ChatMessage> gore$rowBudget,gore$recordBudget;

    @Unique private static boolean gore$extended(){
        return Mod.CHAT.enabled&&Mod.CHAT.get(StudioConfig.CHAT_INFINITE)!=0;
    }

    @Unique private boolean gore$budgetTrimmedRows;

    @Redirect(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/chat/ChatGui;removeMessage(I)V"),require=1,allow=1)
    private void gore$keepReflowHistory(ChatGui gui,int id,Text text,int incomingId,int ticks,boolean refresh){
        // Vanilla's resize loop replays existing records with refresh=true.
        // They should not replace themselves as if they were new keyed messages.
        if(ChatScrollback.replaceOnInsert(gore$extended(),refresh))gui.removeMessage(id);
    }

    @Inject(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",at=@At("RETURN"),require=1,allow=1)
    private void gore$afterBudget(Text text,int id,int ticks,boolean refresh,CallbackInfo ci){
        if(!gore$budgetTrimmedRows)return;
        gore$budgetTrimmedRows=false;
        gore$visible=null;
        if(!refresh)scroll(0);
    }

    @Unique private void gore$endExtendedMode(){
        if((gore$rowBudget==null&&gore$recordBudget==null)||gore$extended())return;
        gore$rowBudget=gore$recordBudget=null;
        int limit=Mod.CHAT.enabled?Mod.CHAT.get(8):100;
        ChatScrollback.trim(messages,limit);
        ChatScrollback.trim(trimmedMessages,limit);
        gore$visible=null;
        scroll(0);
    }

    @Inject(method="reset()V",at=@At("HEAD"),require=1,allow=1)
    private void gore$rewrapBudget(CallbackInfo ci){
        gore$endExtendedMode();
        gore$rowBudget=null;
    }

    @Redirect(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",at=@At(value="INVOKE",
        target="Ljava/util/List;add(ILjava/lang/Object;)V",ordinal=1),require=1,allow=1)
    private void gore$retainRow(List<ChatMessage> list,int index,Object value){
        gore$endExtendedMode();
        if(!gore$extended()){list.add(index,(ChatMessage)value);return;}
        if(gore$rowBudget==null)gore$rowBudget=new ChatScrollback<>(ChatScrollback.ROWS);
        gore$budgetTrimmedRows|=gore$rowBudget.append(list,index,(ChatMessage)value,ChatWeight::units);
    }

    @Redirect(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",at=@At(value="INVOKE",
        target="Ljava/util/List;add(ILjava/lang/Object;)V",ordinal=2),require=1,allow=1)
    private void gore$retainRecord(List<ChatMessage> list,int index,Object value){
        if(!gore$extended()){list.add(index,(ChatMessage)value);return;}
        if(gore$recordBudget==null)gore$recordBudget=new ChatScrollback<>(ChatScrollback.RECORDS);
        gore$recordBudget.append(list,index,(ChatMessage)value,ChatWeight::units);
    }

    // The message each wrapped line came from, so a filter keeps or hides all of its lines.
    @Unique private final java.util.Map<ChatMessage,Text> gore$message=new java.util.WeakHashMap<>();
    @Unique private ChatMessage gore$newestBefore;
    @Inject(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",at=@At("HEAD"))
    private void gore$beforeLines(Text message,int id,int ticks,boolean refresh,CallbackInfo ci){
        gore$newestBefore=trimmedMessages.isEmpty()?null:trimmedMessages.get(0);
        if(!refresh)dev.goreclient.port1710.clips.Moment.said(message.getString());
    }
    @Inject(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",at=@At("RETURN"))
    private void gore$afterLines(Text message,int id,int ticks,boolean refresh,CallbackInfo ci){
        for(ChatMessage row:trimmedMessages){
            if(row==gore$newestBefore)break;
            gore$message.put(row,message);
        }
        gore$newestBefore=null;
    }
    @Unique private String gore$whole(ChatMessage row){
        Text message=gore$message.get(row);
        return (message==null?row.getText():message).getString();
    }

    @Unique private ChatRule gore$rule;
    @Override public ChatRule gore$rule(){return gore$rule;}
    @Unique private List<ChatMessage> gore$visible;
    @Override public void gore$channel(int tab,String query,String player,boolean exclude){
        gore$rule=new ChatRule(tab,query,player,exclude);
        gore$visible=null;
    }
    @Inject(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",at=@At("RETURN"))
    private void gore1710$added(Text message,int id,int ticks,boolean refresh,CallbackInfo ci){gore$visible=null;}
    @Inject(method="removeMessage(I)V",at=@At("RETURN"))
    private void gore1710$removed(int id,CallbackInfo ci){gore$visible=null;}
    @Inject(method="reset()V",at=@At("RETURN"))
    private void gore1710$rewrapped(CallbackInfo ci){gore$visible=null;}

    // Use the same cached rows for painting, wheel bounds and click hit-testing.
    @Redirect(method="render(I)V",at=@At(value="FIELD",
        target="Lnet/minecraft/client/gui/chat/ChatGui;trimmedMessages:Ljava/util/List;",
        opcode=org.objectweb.asm.Opcodes.GETFIELD),require=3,allow=3)
    private List gore1710$paintView(ChatGui chat){return gore$filtered();}
    @Redirect(method="scroll(I)V",at=@At(value="FIELD",
        target="Lnet/minecraft/client/gui/chat/ChatGui;trimmedMessages:Ljava/util/List;",
        opcode=org.objectweb.asm.Opcodes.GETFIELD),require=1,allow=1)
    private List gore1710$scrollView(ChatGui chat){return gore$filtered();}
    @Redirect(method="getMessageAt(II)Lnet/minecraft/text/Text;",at=@At(value="FIELD",
        target="Lnet/minecraft/client/gui/chat/ChatGui;trimmedMessages:Ljava/util/List;",
        opcode=org.objectweb.asm.Opcodes.GETFIELD),require=3,allow=3)
    private List gore1710$hitView(ChatGui chat){return gore$filtered();}
    @Unique private List<ChatMessage> gore$filtered(){
        if(!Mod.CHAT.enabled||Mod.CHAT.get(9)==0||gore$rule==null||gore$rule.isOpen())return trimmedMessages;
        if(gore$visible==null){
            gore$visible=new ArrayList<>();
            for(ChatMessage row:trimmedMessages)
                if(gore$rule.accepts(gore$whole(row)))gore$visible.add(row);
        }
        return gore$visible;
    }

    @Override public List<String> gore$history(){
        List<String> lines=new ArrayList<>(messages.size());
        for(ChatMessage line:messages)lines.add(line.getText().getString());
        return lines;
    }

    @Shadow public abstract void addMessage(Text message,int id);
    @Unique private Text gore$previous;
    @Unique private int gore$lineId;
    @Unique private int gore$copies;
    @Unique private long gore$lastSeen;

    @Inject(method="clear()V",at=@At("HEAD"))
    private void gore1710$resetChat(CallbackInfo ci){
        gore$rowBudget=gore$recordBudget=null;
        gore$previous=null;
        gore$lineId=0;
        gore$rule=null;
        gore$visible=null;
    }

    // Only ordinary incoming messages participate. Leave keyed status lines and
    // history rewrapping to ChatGui. Compare full components, including link styles.
    @Inject(method="addMessage(Lnet/minecraft/text/Text;)V",at=@At("HEAD"),cancellable=true)
    private void gore1710$groupChat(Text message,CallbackInfo ci){
        if(!Mod.CHAT.enabled){
            gore$previous=null;
            return;
        }
        if(Mod.CHAT.get(5)!=0&&ChatRule.plain(message.getString()).trim().isEmpty()){
            ci.cancel();
            return;
        }
        if(Mod.CHAT.get(6)==0){
            gore$previous=null;
            return;
        }
        long now=System.nanoTime();
        if(gore$previous!=null&&now-gore$lastSeen<=Mod.CHAT.get(7)*1_000_000_000L
                &&gore$previous.equals(message)){
            gore$copies++;
        }else{
            gore$previous=message.copy();
            gore$copies=1;
            gore$lineId=gore$lineId==Integer.MIN_VALUE?-1:gore$lineId-1;
        }
        gore$lastSeen=now;
        // A neutral parent keeps the count outside any clickable message span.
        Text display=gore$copies==1?message:new LiteralText("").append(message.copy())
            .append(new LiteralText(" \u00a77×"+gore$copies));
        addMessage(display,gore$lineId);
        ci.cancel();
    }

    @ModifyConstant(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",constant=@Constant(intValue=100,ordinal=0),require=1,allow=1)
    private int gore$chatRowLimit(int vanilla){
        return gore$extended()?ChatScrollback.ROWS:Mod.CHAT.enabled?Mod.CHAT.get(8):vanilla;
    }

    @ModifyConstant(method="addMessage(Lnet/minecraft/text/Text;IIZ)V",constant=@Constant(intValue=100,ordinal=1),require=1,allow=1)
    private int gore$chatRecordLimit(int vanilla){
        return gore$extended()?ChatScrollback.RECORDS:Mod.CHAT.enabled?Mod.CHAT.get(8):vanilla;
    }

    @ModifyArg(method="render(I)V",at=@At(value="INVOKE",ordinal=0,
        target="Lnet/minecraft/client/gui/chat/ChatGui;fill(IIIII)V"),index=4,require=1,allow=1)
    private int gore1710$chatPanel(int color) {
        if(!Mod.CHAT.enabled)return color;
        int alpha=Math.min(255,(color>>>24)*Mod.CHAT.get(0)/50);
        return alpha<<24 | StudioColors.argb(Mod.CHAT.get(1))&0xffffff;
    }

    @Redirect(method="render(I)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/ChatMessage;getTimeOfCreation()I"),require=1,allow=1)
    private int gore1710$displayAge(ChatMessage message,int ticks) {
        int original=message.getTimeOfCreation();
        if(!Mod.CHAT.enabled || Mod.CHAT.get(2)==10)return original;
        long age=Math.max(0,ticks-original);
        // Adjust the render-only clock for vanilla's 200-tick fade, never chat history.
        return ticks-(int)Math.min(201L,age*10L/Mod.CHAT.get(2));
    }

    @Redirect(method="render(I)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;III)I"),require=1,allow=1)
    private int gore1710$chatText(TextRenderer font,String text,int x,int y,int color) {
        if(!Mod.CHAT.enabled)return font.drawWithShadow(text,x,y,color);
        int shade=StudioColors.tintText(color,Mod.CHAT.get(4));
        return Mod.CHAT.get(3)==0 ? font.draw(text,x,y,shade):font.drawWithShadow(text,x,y,shade);
    }
}
