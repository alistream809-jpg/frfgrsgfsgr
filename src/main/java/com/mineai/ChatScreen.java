package com.mineai;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import java.util.*;

public class ChatScreen extends Screen {
    private static final List<String[]> HISTORY = new ArrayList<>(); // {role, text}; role: user/assistant/error
    private static boolean loading = false;

    private EditBox input;
    private Button ctxBtn;
    private int px, pw, scroll, maxScroll;

    private record Bub(List<FormattedCharSequence> lines, int w, int kind) { }

    public ChatScreen() { super(Component.literal("MineAI Chat")); }

    private Component ctxLabel() { return Component.literal("Ctx: " + (Cfg.context() ? "ON" : "OFF")); }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 460);
        px = (width - pw) / 2;
        int by = height - 28;
        input = new EditBox(font, px + 6, by, pw - 12 - 52, 20, Component.empty());
        input.setMaxLength(500);
        input.setHint(Component.literal("Ask anything about Minecraft..."));
        addRenderableWidget(input);
        addRenderableWidget(Button.builder(Component.literal("Send"), b -> send()).bounds(px + pw - 54, by, 48, 20).build());
        int bx = px + pw - 6 - 34;
        addRenderableWidget(Button.builder(Component.literal("API"), b -> minecraft.setScreen(new SetupScreen())).bounds(bx, 11, 34, 16).build());
        bx -= 42;
        addRenderableWidget(Button.builder(Component.literal("Clear"), b -> { HISTORY.clear(); scroll = 0; }).bounds(bx, 11, 40, 16).build());
        bx -= 42;
        addRenderableWidget(Button.builder(Component.literal("Copy"), b -> copyLast()).bounds(bx, 11, 40, 16).build());
        bx -= 38;
        addRenderableWidget(Button.builder(Component.literal("Inv"), b -> minecraft.setScreen(new InvScreen())).bounds(bx, 11, 36, 16).build());
        bx -= 34;
        addRenderableWidget(Button.builder(Component.literal("Gun"), b -> minecraft.setScreen(new GunScreen())).bounds(bx, 11, 32, 16).build());
        bx -= 60;
        ctxBtn = addRenderableWidget(Button.builder(ctxLabel(), b -> { Cfg.context(!Cfg.context()); b.setMessage(ctxLabel()); }).bounds(bx, 11, 58, 16).build());
        setInitialFocus(input);
    }

    private void copyLast() {
        for (int i = HISTORY.size() - 1; i >= 0; i--)
            if (HISTORY.get(i)[0].equals("assistant")) { minecraft.keyboardHandler.setClipboard(HISTORY.get(i)[1]); return; }
    }

    private static String buildContext() {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null) return "";
        Map<String, Integer> inv = new TreeMap<>();
        for (ItemStack s : p.getInventory().items)
            if (!s.isEmpty()) inv.merge(s.getHoverName().getString(), s.getCount(), Integer::sum);
        String biome = p.level().getBiome(p.blockPosition()).unwrapKey().map(k -> k.location().toString()).orElse("?");
        return "Player context (shared with permission): health " + (int) p.getHealth() + "/20, hunger "
                + p.getFoodData().getFoodLevel() + "/20, dimension " + p.level().dimension().location()
                + ", position " + p.blockPosition().toShortString() + ", biome " + biome
                + ", game mode " + (mc.gameMode == null ? "?" : mc.gameMode.getPlayerMode().getName())
                + ", inventory: " + inv + ".";
    }

    private void send() {
        String t = input.getValue().trim();
        if (t.isEmpty() || loading) return;
        input.setValue("");
        HISTORY.add(new String[]{"user", t});
        scroll = 0;
        loading = true;
        List<String[]> all = new ArrayList<>();
        for (String[] m : HISTORY) if (!m[0].equals("error")) all.add(m);
        int from = Math.max(0, all.size() - 20);
        List<String[]> snap = new ArrayList<>(all.subList(from, all.size()));
        String ctx = Cfg.context() ? buildContext() : "";
        Api.ask(snap, ctx).whenComplete((r, e) -> Minecraft.getInstance().execute(() -> {
            loading = false;
            if (e != null) {
                Throwable c = e.getCause() != null ? e.getCause() : e;
                HISTORY.add(new String[]{"error", String.valueOf(c.getMessage())});
            } else {
                Actions.Result res = Actions.process(r);
                if (!res.text().isEmpty()) HISTORY.add(new String[]{"assistant", res.text()});
                for (String d : res.done()) HISTORY.add(new String[]{d.startsWith("OK") ? "assistant" : "error", d});
                if (res.text().isEmpty() && res.done().isEmpty()) HISTORY.add(new String[]{"error", "Empty response."});
            }
        }));
    }

    private List<Bub> bubbles(int maxW) {
        List<String[]> all = new ArrayList<>(HISTORY);
        if (loading) all.add(new String[]{"assistant", ".".repeat((int) (System.currentTimeMillis() / 400 % 3) + 1)});
        List<Bub> r = new ArrayList<>();
        for (String[] m : all) {
            String txt = m[1].replace("**", "").replace("`", "");
            List<FormattedCharSequence> ls = font.split(Component.literal(txt), maxW);
            int w = 0;
            for (var l : ls) w = Math.max(w, font.width(l));
            r.add(new Bub(ls, w, m[0].equals("user") ? 0 : m[0].equals("error") ? 2 : 1));
        }
        return r;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.fill(px, 8, px + pw, height - 6, 0xE0101018);
        g.renderOutline(px, 8, pw, height - 14, 0xFF3A3A4A);
        if (pw >= 400) g.drawString(font, "MineAI Assistant", px + 8, 15, 0xFFFFFFFF);
        int top = 30, bot = height - 34, viewH = bot - top;
        List<Bub> bs = bubbles((int) (pw * 0.78) - 10);
        int total = 4;
        for (Bub b : bs) total += b.lines().size() * 10 + 10;
        maxScroll = Math.max(0, total - viewH);
        scroll = Math.min(scroll, maxScroll);
        int y = total < viewH ? top + 4 : bot - total + scroll + 4;
        g.enableScissor(px + 1, top, px + pw - 1, bot);
        for (Bub b : bs) {
            int h = b.lines().size() * 10 + 6, bw = b.w() + 10;
            int x = b.kind() == 0 ? px + pw - 8 - bw : px + 8;
            int col = b.kind() == 0 ? 0xFF2F5BD8 : b.kind() == 2 ? 0xFF8B2A2A : 0xFF2A2A38;
            g.fill(x, y, x + bw, y + h, col);
            int ty = y + 3;
            for (var l : b.lines()) { g.drawString(font, l, x + 5, ty, 0xFFFFFFFF); ty += 10; }
            y += h + 4;
        }
        g.disableScissor();
        if (HISTORY.isEmpty() && !loading)
            g.drawCenteredString(font, "Ask me anything about Minecraft!", width / 2, height / 2, 0xFFAAAAAA);
        super.render(g, mx, my, pt);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double d) {
        scroll = Math.max(0, Math.min(maxScroll, scroll + (int) (d * 14)));
        return true;
    }

    @Override
    public boolean keyPressed(int k, int s, int m) {
        if ((k == 257 || k == 335) && input.isFocused()) { send(); return true; }
        return super.keyPressed(k, s, m);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
