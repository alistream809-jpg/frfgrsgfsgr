package com.mineai;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import java.util.*;

public class InvScreen extends Screen {
    private static final List<String[]> LOG = new ArrayList<>(); // {kind, text}: user/ai/ok/err
    private static boolean loading = false;
    private static final int CELL = 20;
    private EditBox input;
    private int px, pw;

    public InvScreen() { super(Component.literal("MineAI Inventory")); }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 460);
        px = (width - pw) / 2;
        int by = height - 28;
        input = new EditBox(font, px + 6, by, pw - 12 - 52, 20, Component.empty());
        input.setMaxLength(300);
        input.setHint(Component.literal("e.g. give me 64 apples"));
        addRenderableWidget(input);
        addRenderableWidget(Button.builder(Component.literal("Send"), b -> send()).bounds(px + pw - 54, by, 48, 20).build());
        addRenderableWidget(Button.builder(Component.literal("API"), b -> minecraft.setScreen(new SetupScreen())).bounds(px + pw - 40, 11, 34, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Chat"), b -> minecraft.setScreen(new ChatScreen())).bounds(px + pw - 82, 11, 38, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Gun"), b -> minecraft.setScreen(new GunScreen())).bounds(px + pw - 116, 11, 32, 16).build());
        setInitialFocus(input);
    }

    private static String invContext() {
        var p = Minecraft.getInstance().player;
        Map<String, Integer> inv = new TreeMap<>();
        if (p != null)
            for (ItemStack s : p.getInventory().items)
                if (!s.isEmpty()) inv.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
        return "The player is using the Inventory Manager screen (their inventory is visible to them). Current inventory (item id = count): "
                + inv + ". If the request is about getting items, max health/healing or speed, include the action block. "
                + "Keep the text part to one short sentence in the player's language.";
    }

    private void send() {
        String t = input.getValue().trim();
        if (t.isEmpty() || loading || minecraft.player == null) return;
        input.setValue("");
        LOG.add(new String[]{"user", "> " + t});
        while (LOG.size() > 60) LOG.remove(0);
        loading = true;
        List<String[]> h = new ArrayList<>();
        h.add(new String[]{"user", t});
        Api.ask(h, invContext()).whenComplete((r, e) -> Minecraft.getInstance().execute(() -> {
            loading = false;
            if (e != null) {
                Throwable c = e.getCause() != null ? e.getCause() : e;
                LOG.add(new String[]{"err", String.valueOf(c.getMessage())});
            } else {
                Actions.Result res = Actions.process(r);
                if (!res.text().isEmpty()) LOG.add(new String[]{"ai", res.text()});
                for (String d : res.done()) LOG.add(new String[]{d.startsWith("OK") ? "ok" : "err", d});
                if (res.text().isEmpty() && res.done().isEmpty()) LOG.add(new String[]{"err", "Empty response."});
            }
        }));
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.fill(px, 8, px + pw, height - 6, 0xE0101018);
        g.renderOutline(px, 8, pw, height - 14, 0xFF3A3A4A);
        g.drawString(font, "Inventory Manager", px + 8, 15, 0xFFFFFFFF);
        int gx = (width - 9 * CELL) / 2, gy = 30;
        ItemStack hover = ItemStack.EMPTY;
        var p = minecraft.player;
        if (p != null) {
            for (int i = 0; i < 36; i++) {
                int row = i < 9 ? 3 : (i - 9) / 9, col = i < 9 ? i : (i - 9) % 9;
                int x = gx + col * CELL, y = gy + row * CELL + (row == 3 ? 6 : 0);
                g.fill(x, y, x + CELL - 2, y + CELL - 2, 0xFF4A4A5A);
                g.fill(x + 1, y + 1, x + CELL - 3, y + CELL - 3, 0xFF1C1C26);
                ItemStack s = p.getInventory().items.get(i);
                if (!s.isEmpty()) {
                    g.renderItem(s, x + 1, y + 1);
                    g.renderItemDecorations(font, s, x + 1, y + 1);
                    if (mx >= x && mx < x + CELL - 2 && my >= y && my < y + CELL - 2) hover = s;
                }
            }
        }
        int logTop = gy + 4 * CELL + 12, logBot = height - 34;
        List<String[]> all = new ArrayList<>(LOG);
        if (loading) all.add(new String[]{"ai", "Thinking" + ".".repeat((int) (System.currentTimeMillis() / 400 % 3) + 1)});
        if (all.isEmpty()) {
            g.drawString(font, "Tell the AI what you need: items, health, speed.", px + 8, logTop, 0xFFAAAAAA);
        }
        List<FormattedCharSequence> ls = new ArrayList<>();
        List<Integer> cols = new ArrayList<>();
        for (String[] m : all) {
            int c = switch (m[0]) {
                case "user" -> 0xFF8FB1FF;
                case "ok" -> 0xFF6BE675;
                case "err" -> 0xFFFF6B6B;
                default -> 0xFFFFFFFF;
            };
            for (var l : font.split(Component.literal(m[1]), pw - 16)) { ls.add(l); cols.add(c); }
        }
        int maxLines = Math.max(0, (logBot - logTop) / 10);
        int y = logTop;
        for (int i = Math.max(0, ls.size() - maxLines); i < ls.size(); i++) {
            g.drawString(font, ls.get(i), px + 8, y, cols.get(i));
            y += 10;
        }
        super.render(g, mx, my, pt);
        if (!hover.isEmpty()) g.renderTooltip(font, hover, mx, my);
    }

    @Override
    public boolean keyPressed(int k, int s, int m) {
        if ((k == 257 || k == 335) && input.isFocused()) { send(); return true; }
        return super.keyPressed(k, s, m);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
