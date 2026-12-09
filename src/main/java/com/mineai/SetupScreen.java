package com.mineai;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

public class SetupScreen extends Screen {
    private int pi;
    private EditBox model, key;
    private Button provBtn;
    private String status = "";

    public SetupScreen() {
        super(Component.literal("MineAI Setup"));
        pi = Cfg.idx(Cfg.provider());
    }

    private Component provLabel() { return Component.literal("Provider: " + Cfg.NAMES[pi] + "  (click)"); }

    private void load() {
        model.setValue(Cfg.model(Cfg.PROVIDERS[pi]));
        key.setValue(Cfg.key(Cfg.PROVIDERS[pi]));
    }

    private void saveFields() {
        Cfg.set(Cfg.PROVIDERS[pi], model.getValue().trim(), key.getValue().trim());
    }

    @Override
    protected void init() {
        int cx = width / 2, w = 260, y = height / 2 - 70;
        provBtn = addRenderableWidget(Button.builder(provLabel(), b -> {
            saveFields();
            pi = (pi + 1) % Cfg.PROVIDERS.length;
            load();
            b.setMessage(provLabel());
        }).bounds(cx - w / 2, y, w, 20).build());
        model = new EditBox(font, cx - w / 2, y + 42, w, 20, Component.literal("Model"));
        model.setMaxLength(100);
        addRenderableWidget(model);
        key = new EditBox(font, cx - w / 2, y + 84, w, 20, Component.literal("API Key"));
        key.setMaxLength(400);
        key.setHint(Component.literal("Paste API key here (Ctrl+V)"));
        key.setFormatter((s, i) -> FormattedCharSequence.forward("*".repeat(s.length()), Style.EMPTY));
        addRenderableWidget(key);
        addRenderableWidget(Button.builder(Component.literal("OK"), b -> ok()).bounds(cx - w / 2, y + 116, w / 2 - 2, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> onClose()).bounds(cx + 2, y + 116, w / 2 - 2, 20).build());
        load();
        setInitialFocus(key);
    }

    private void ok() {
        if (key.getValue().isBlank()) { status = "Please paste an API key first."; return; }
        saveFields();
        Cfg.provider(Cfg.PROVIDERS[pi]);
        Cfg.save();
        minecraft.setScreen(new ChatScreen());
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        int cx = width / 2, y = height / 2 - 70;
        g.drawCenteredString(font, "MineAI Assistant - API Settings", cx, y - 22, 0xFFFFFFFF);
        g.drawString(font, "Model", cx - 130, y + 31, 0xFFAAAAAA);
        g.drawString(font, "API Key", cx - 130, y + 73, 0xFFAAAAAA);
        g.drawCenteredString(font, "Gemini key: aistudio.google.com/apikey", cx, y + 144, 0xFF888888);
        g.drawCenteredString(font, "Key is saved in plain text: config/mineai.properties", cx, y + 156, 0xFF888888);
        if (!status.isEmpty()) g.drawCenteredString(font, status, cx, y + 170, 0xFFFF5555);
        super.render(g, mx, my, pt);
    }

    @Override
    public boolean keyPressed(int k, int s, int m) {
        if ((k == 257 || k == 335) && (key.isFocused() || model.isFocused())) { ok(); return true; }
        return super.keyPressed(k, s, m);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
