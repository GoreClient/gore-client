package gg.gore.client.gui;

import gg.gore.client.hud.HudProfiles;
import gg.gore.client.hud.HudProfiles.Profile;
import gg.gore.client.hud.HudProfiles.Widget;
import java.io.IOException;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import org.lwjgl.input.Keyboard;

public final class GoreSettingsScreen extends Screen {
    public static final int MENU_BUTTON_ID = 8701;
    private static final int PROFILE_BUTTON = 0;
    private static final int BACK_BUTTON = 1;
    private static final int PERFORMANCE_BUTTON = 2;
    private static final int WIDGET_BUTTON = 10;
    private static final Widget[] WIDGETS = Widget.values();
    private static final Profile[] PROFILES = Profile.values();
    private static final int WIDGET_ROWS = (WIDGETS.length + 1) / 2;
    private static final int PANEL_HEIGHT = 49 + 22 * WIDGET_ROWS;
    private final Screen parent;
    private final HudProfiles profiles = HudProfiles.get();
    private String error;

    public GoreSettingsScreen(Screen parent) {
        this.parent = parent;
    }

    @Override
    public void init() {
        buttons.clear();
        int center = width / 2;
        int top = top();
        buttons.add(new ButtonWidget(PROFILE_BUTTON, center - 80, top, 160, 20,
            "Profile: " + profiles.name(profiles.current())));
        for (int i = 0; i < WIDGETS.length; i++) {
            Widget widget = WIDGETS[i];
            int x = center - 124 + 128 * (i % 2);
            int y = top + 25 + 22 * (i / 2);
            buttons.add(new ButtonWidget(WIDGET_BUTTON + i, x, y, 120, 20,
                widget.label + ": " + (profiles.enabled(widget) ? "On" : "Off")));
        }
        buttons.add(new ButtonWidget(PERFORMANCE_BUTTON, center - 124, top + PANEL_HEIGHT - 20, 120, 20, "Performance…"));
        buttons.add(new ButtonWidget(BACK_BUTTON, center + 4, top + PANEL_HEIGHT - 20, 120, 20, "Done"));
    }

    @Override
    protected void buttonClicked(ButtonWidget button) {
        if (button.id == BACK_BUTTON) {
            minecraft.openScreen(parent);
            return;
        }
        if (button.id == PERFORMANCE_BUTTON) {
            minecraft.openScreen(new PerformanceScreen(this));
            return;
        }
        try {
            if (button.id == PROFILE_BUTTON) {
                for(int n=1;n<PROFILES.length;n++){
                    Profile candidate=PROFILES[(profiles.current().ordinal()+n)%PROFILES.length];
                    if(profiles.exists(candidate)){profiles.select(candidate);break;}
                }
            } else if (button.id >= WIDGET_BUTTON && button.id < WIDGET_BUTTON + WIDGETS.length) {
                profiles.toggle(WIDGETS[button.id - WIDGET_BUTTON]);
            }
            error = null;
            // Preserve button identity through mouse release and keyboard navigation.
            buttons.get(0).message = "Profile: " + profiles.name(profiles.current());
            for (int i = 0; i < WIDGETS.length; i++) {
                Widget widget = WIDGETS[i];
                buttons.get(i + 1).message = widget.label + ": " + (profiles.enabled(widget) ? "On" : "Off");
            }
        } catch (IOException problem) {
            error = "Could not save HUD settings";
            System.err.println("Gore: " + error + ": " + problem.getMessage());
        }
    }

    @Override
    protected void keyPressed(char chr, int key) {
        if (key == Keyboard.KEY_ESCAPE) minecraft.openScreen(parent);
        else super.keyPressed(chr, key);
    }

    @Override
    public void render(int mouseX, int mouseY, float tickDelta) {
        renderBackground();
        int top = top();
        drawCenteredString(textRenderer, "Gore HUD", width / 2, top - 15, 0xfffff3f4);
        if (error != null) drawCenteredString(textRenderer, error, width / 2, top + PANEL_HEIGHT + 3, 0xffff9988);
        super.render(mouseX, mouseY, tickDelta);
    }

    private int top() {
        return Math.max(24, (height - PANEL_HEIGHT) / 2);
    }
}
