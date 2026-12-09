package com.mineai;

import com.google.gson.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import java.util.*;
import java.util.regex.*;

/** Validates AI-suggested actions and runs them as normal vanilla commands (server permissions apply). */
public final class Actions {
    private static final Pattern TAG = Pattern.compile("\\[\\[ACTION\\]\\](.*?)\\[\\[/ACTION\\]\\]", Pattern.DOTALL);

    public record Result(String text, List<String> done) { }

    public static Result process(String reply) {
        Matcher m = TAG.matcher(reply);
        String text = m.replaceAll("").trim();
        int i = text.indexOf("[[ACTION]]");
        if (i >= 0) text = text.substring(0, i).trim();
        List<String> done = new ArrayList<>();
        m.reset();
        while (m.find()) run(m.group(1), done);
        return new Result(text, done);
    }

    private static void run(String json, List<String> out) {
        try {
            json = json.trim().replaceAll("^```(json)?|```$", "").trim();
            JsonElement root = JsonParser.parseString(json);
            JsonArray arr = root.isJsonArray() ? root.getAsJsonArray() : root.getAsJsonObject().getAsJsonArray("actions");
            if (arr == null) { out.add("FAILED: invalid action format."); return; }
            int n = 0;
            for (JsonElement e : arr) {
                if (++n > 8) break;
                exec(e.getAsJsonObject(), out);
            }
        } catch (RuntimeException ex) {
            out.add("FAILED: invalid action ignored.");
        }
    }

    private static void cmd(String c) { Minecraft.getInstance().getConnection().sendCommand(c); }

    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    private static void exec(JsonObject a, List<String> out) {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.getConnection() == null) { out.add("FAILED: you are not in a world."); return; }
        if (!p.hasPermissions(2)) {
            out.add("FAILED: no permission. Cheats / operator level 2 is required (server rules are respected).");
            return;
        }
        String type = a.has("type") ? a.get("type").getAsString() : "";
        switch (type) {
            case "give" -> {
                ResourceLocation id = ResourceLocation.tryParse(a.get("item").getAsString());
                if (id == null || !BuiltInRegistries.ITEM.containsKey(id)
                        || id.equals(BuiltInRegistries.ITEM.getKey(Items.AIR))) {
                    out.add("FAILED: unknown item " + a.get("item").getAsString());
                    return;
                }
                int cnt = (int) clamp(a.has("count") ? a.get("count").getAsInt() : 1, 1, 2304);
                cmd("give @s " + id + " " + cnt);
                out.add("OK: gave " + cnt + " x " + id);
            }
            case "health" -> {
                int max = (int) clamp(a.has("max") ? a.get("max").getAsInt() : 20, 2, 200);
                cmd("attribute @s minecraft:generic.max_health base set " + max);
                if (!a.has("heal") || a.get("heal").getAsBoolean()) cmd("effect give @s minecraft:instant_health 1 30 true");
                out.add("OK: max health set to " + max + " (" + (max / 2.0) + " hearts), healed.");
            }
            case "speed" -> {
                double mul = clamp(a.get("multiplier").getAsDouble(), 0.1, 5.0);
                cmd("attribute @s minecraft:generic.movement_speed base set " + String.format(Locale.ROOT, "%.4f", 0.1 * mul));
                out.add("OK: speed set to x" + String.format(Locale.ROOT, "%.2f", mul));
            }
            case "reset" -> {
                cmd("attribute @s minecraft:generic.movement_speed base set 0.1");
                cmd("attribute @s minecraft:generic.max_health base set 20");
                out.add("OK: speed and max health reset to default.");
            }
            default -> out.add("FAILED: unsupported action '" + type + "'.");
        }
    }
}
