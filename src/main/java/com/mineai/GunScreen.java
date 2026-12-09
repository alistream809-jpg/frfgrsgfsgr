package com.mineai;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Lighting;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.*;

public class GunScreen extends Screen {
    private static final Pattern GUN = Pattern.compile("\\[\\[GUN\\]\\](.*?)\\[\\[/GUN\\]\\]", Pattern.DOTALL);
    private static List<ItemStack> BUILT = new ArrayList<>();
    private static final List<String> INFO = new ArrayList<>();
    private static final List<String[]> LOG = new ArrayList<>();
    private static boolean loading = false;

    private EditBox input;
    private int px, pw, pvx, pvy, pvw, pvh;
    private float yaw = -30, pitch = 10;
    private boolean dragging;
    private long lastDrag;

    public GunScreen() { super(Component.literal("MineAI Gun Smith")); }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 460);
        px = (width - pw) / 2;
        pvx = px + 8;
        pvy = 30;
        pvw = pw / 2 - 12;
        pvh = Math.max(60, Math.min(110, height - 130));
        int by = height - 28;
        input = new EditBox(font, px + 6, by, pw - 12 - 104, 20, Component.empty());
        input.setMaxLength(300);
        input.setHint(Component.literal("e.g. build me a very strong sniper"));
        addRenderableWidget(input);
        addRenderableWidget(Button.builder(Component.literal("Send"), b -> send()).bounds(px + pw - 102, by, 48, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Take"), b -> take()).bounds(px + pw - 52, by, 46, 20).build());
        addRenderableWidget(Button.builder(Component.literal("API"), b -> minecraft.setScreen(new SetupScreen())).bounds(px + pw - 40, 11, 34, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Chat"), b -> minecraft.setScreen(new ChatScreen())).bounds(px + pw - 82, 11, 38, 16).build());
        addRenderableWidget(Button.builder(Component.literal("Inv"), b -> minecraft.setScreen(new InvScreen())).bounds(px + pw - 118, 11, 32, 16).build());
        setInitialFocus(input);
    }

    private static String ctxFor(String catalog) {
        return "You are now the TACZ (Timeless and Classics Zero) Gun Smith. The player wants a custom gun build. "
            + "Pick the strongest sensible build for the request: the highest-damage gun of the requested type, the best scope for its role, "
            + "a suppressor or other muzzle device if compatible, the highest extended magazine level, plus stock/grip/laser if useful. "
            + "Use ONLY ids from the lists below (never include a trailing '(magN)' note). Use each slot type at most once and skip slot types with no suitable id. "
            + "Reply with ONE short sentence in the player's language, then exactly one block: "
            + "[[GUN]]{\"gun\":\"ns:gun\",\"fire_mode\":\"SEMI\",\"attachments\":{\"scope\":\"ns:id\",\"muzzle\":\"ns:id\",\"stock\":\"ns:id\",\"grip\":\"ns:id\",\"laser\":\"ns:id\",\"extended_mag\":\"ns:id\"},\"ammo_stacks\":2}[[/GUN]]. "
            + "Do NOT use [[ACTION]] here.\n" + catalog;
    }

    private void send() {
        String t = input.getValue().trim();
        if (t.isEmpty() || loading) return;
        if (!Tacz.loaded()) { LOG.add(new String[]{"err", "TACZ is not installed (mod id 'tacz')."}); return; }
        input.setValue("");
        LOG.add(new String[]{"user", "> " + t});
        while (LOG.size() > 40) LOG.remove(0);
        loading = true;
        List<String[]> h = new ArrayList<>();
        h.add(new String[]{"user", t});
        CompletableFuture.supplyAsync(Tacz::get).thenCompose(cat -> {
            if (cat.guns.isEmpty())
                throw new Api.ApiError("No TACZ gun packs found in the 'tacz' folder. Launch the game once with TACZ, or try /tacz reload.");
            return Api.ask(h, ctxFor(Tacz.catalog(cat, t))).thenApply(r -> Map.entry(cat, r));
        }).whenComplete((res, e) -> Minecraft.getInstance().execute(() -> {
            loading = false;
            if (e != null) {
                Throwable c = e.getCause() != null ? e.getCause() : e;
                LOG.add(new String[]{"err", String.valueOf(c.getMessage())});
                return;
            }
            String r = res.getValue();
            Matcher m = GUN.matcher(r);
            String text = m.replaceAll("").trim();
            int i = text.indexOf("[[GUN]]");
            if (i >= 0) text = text.substring(0, i).trim();
            if (!text.isEmpty()) LOG.add(new String[]{"ai", text});
            m.reset();
            if (!m.find()) { LOG.add(new String[]{"err", "The AI did not return a gun build. Try rephrasing."}); return; }
            try {
                String js = m.group(1).trim().replaceAll("^```(json)?|```$", "").trim();
                JsonObject spec = JsonParser.parseString(js).getAsJsonObject();
                Tacz.Built b = Tacz.build(spec, res.getKey());
                BUILT = new ArrayList<>(b.stacks());
                INFO.clear();
                INFO.addAll(b.info());
                for (String n : b.notes()) LOG.add(new String[]{"err", n});
                LOG.add(new String[]{"ok", "Built! Drag the preview to rotate. Press Take to get it."});
            } catch (RuntimeException ex) {
                LOG.add(new String[]{"err", "Build failed: " + ex.getMessage()});
            }
        }));
    }

    private void take() {
        if (BUILT.isEmpty()) { LOG.add(new String[]{"err", "Nothing to take yet. Ask for a gun first."}); return; }
        String r = Give.give(BUILT);
        LOG.add(new String[]{r.startsWith("OK") ? "ok" : "err", r});
    }

    @Override
    public void tick() {
        if (!dragging && System.currentTimeMillis() - lastDrag > 2500) yaw += 1.5f;
    }

    private boolean inPreview(double x, double y) { return x >= pvx && x < pvx + pvw && y >= pvy && y < pvy + pvh; }

    @Override
    public boolean mouseClicked(double x, double y, int b) {
        if (b == 0 && inPreview(x, y)) { dragging = true; lastDrag = System.currentTimeMillis(); return true; }
        return super.mouseClicked(x, y, b);
    }

    @Override
    public boolean mouseDragged(double x, double y, int b, double dx, double dy) {
        if (dragging) {
            yaw += (float) dx * 1.2f;
            pitch = Math.max(-80, Math.min(80, pitch + (float) dy * 0.8f));
            lastDrag = System.currentTimeMillis();
            return true;
        }
        return super.mouseDragged(x, y, b, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int b) {
        dragging = false;
        return super.mouseReleased(x, y, b);
    }

    private void renderGun(GuiGraphics g, ItemStack s, float cx, float cy, float size) {
        ItemRenderer ir = minecraft.getItemRenderer();
        BakedModel model = ir.getModel(s, minecraft.level, minecraft.player, 0);
        PoseStack ps = g.pose();
        ps.pushPose();
        ps.translate(cx, cy, 150);
        ps.mulPoseMatrix(new Matrix4f().scaling(1, -1, 1));
        ps.scale(size, size, size);
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        boolean flat = !model.usesBlockLight();
        if (flat) Lighting.setupForFlatItems();
        ir.render(s, ItemDisplayContext.GUI, false, ps, g.bufferSource(), 15728880, OverlayTexture.NO_OVERLAY, model);
        g.flush();
        if (flat) Lighting.setupFor3DItems();
        ps.popPose();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        renderBackground(g);
        g.fill(px, 8, px + pw, height - 6, 0xE0101018);
        g.renderOutline(px, 8, pw, height - 14, 0xFF3A3A4A);
        if (pw >= 400) g.drawString(font, "Gun Smith (TACZ)", px + 8, 15, 0xFFFFFFFF);
        g.fill(pvx, pvy, pvx + pvw, pvy + pvh, 0xFF1C1C26);
        g.renderOutline(pvx, pvy, pvw, pvh, 0xFF4A4A5A);
        if (BUILT.isEmpty()) {
            g.drawCenteredString(font, "Ask for a gun build", pvx + pvw / 2, pvy + pvh / 2 - 4, 0xFFAAAAAA);
        } else {
            g.enableScissor(pvx + 1, pvy + 1, pvx + pvw - 1, pvy + pvh - 1);
            renderGun(g, BUILT.get(0), pvx + pvw / 2f, pvy + pvh / 2f, Math.min(pvw, pvh) * 0.85f);
            g.disableScissor();
        }
        // info panel
        int ix = pvx + pvw + 8, iy = pvy, iw = px + pw - 8 - ix;
        for (String line : INFO) {
            for (FormattedCharSequence l : font.split(Component.literal(line), iw)) {
                if (iy + 10 > pvy + pvh) break;
                g.drawString(font, l, ix, iy, 0xFFDDDDDD);
                iy += 10;
            }
        }
        // log
        int logTop = pvy + pvh + 8, logBot = height - 34;
        List<String[]> all = new ArrayList<>(LOG);
        if (!Tacz.loaded()) all.add(new String[]{"err", "TACZ is not detected. Install Timeless and Classics Zero (Forge 1.20.1)."});
        if (loading) all.add(new String[]{"ai", "Building" + ".".repeat((int) (System.currentTimeMillis() / 400 % 3) + 1)});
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
    }

    @Override
    public boolean keyPressed(int k, int s, int m) {
        if ((k == 257 || k == 335) && input.isFocused()) { send(); return true; }
        return super.keyPressed(k, s, m);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
