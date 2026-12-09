package com.mineai;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** Puts items in the player's inventory without bypassing permissions. */
public final class Give {
    public static String give(List<ItemStack> items) {
        Minecraft mc = Minecraft.getInstance();
        var p = mc.player;
        if (p == null || mc.getConnection() == null) return "ERR: you are not in a world.";
        var srv = mc.getSingleplayerServer();
        if (srv != null) {
            var sp = srv.getPlayerList().getPlayer(p.getUUID());
            if (sp == null) return "ERR: player not found on the local server.";
            if (!(sp.hasPermissions(2) || sp.isCreative())) return "ERR: no permission. Cheats (op level 2) or creative mode is required.";
            List<ItemStack> copies = new ArrayList<>();
            for (ItemStack s : items) copies.add(s.copy());
            srv.execute(() -> {
                for (ItemStack s : copies) if (!sp.getInventory().add(s)) sp.drop(s, false);
                sp.containerMenu.broadcastChanges();
            });
            return "OK: added " + items.size() + " item stack(s) to your inventory.";
        }
        if (p.isCreative() && mc.gameMode != null) {
            var inv = p.getInventory().items;
            for (ItemStack s : items) {
                int slot = -1;
                for (int i = 0; i < 36; i++) if (inv.get(i).isEmpty()) { slot = i; break; }
                if (slot < 0) return "ERR: inventory is full.";
                inv.set(slot, s.copy());
                mc.gameMode.handleCreativeModeItemAdd(s.copy(), slot < 9 ? 36 + slot : slot);
            }
            return "OK: added " + items.size() + " item stack(s) (creative).";
        }
        if (!p.hasPermissions(2)) return "ERR: no permission (op level 2 or creative required on this server).";
        for (ItemStack s : items) {
            String cmd = "give @s " + BuiltInRegistries.ITEM.getKey(s.getItem()) + (s.hasTag() ? s.getTag().toString() : "") + " " + s.getCount();
            if (cmd.length() > 256) return "ERR: item data is too long for a server command. Use creative mode or singleplayer.";
            mc.getConnection().sendCommand(cmd);
        }
        return "OK: sent give command(s).";
    }
}
