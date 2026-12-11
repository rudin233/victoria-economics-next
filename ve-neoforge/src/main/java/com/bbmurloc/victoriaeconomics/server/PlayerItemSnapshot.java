package com.bbmurloc.victoriaeconomics.server;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/** Reads the authoritative file afresh. A backup or an older matching slot cannot confirm an operation. */
final class PlayerItemSnapshot {
    static final String MARKER = "ve_practical_item_operation";

    private PlayerItemSnapshot() {}

    static boolean matches(Path playerDirectory, UUID player, UUID operation, int dataVersion, int slot,
            CompoundTag expectedItem) throws IOException {
        var root = NbtIo.readCompressed(playerDirectory.resolve(player + ".dat"), NbtAccounter.create(8L << 20));
        if (!root.contains("DataVersion", Tag.TAG_INT) || root.getInt("DataVersion") != dataVersion
                || !root.hasUUID("UUID") || !player.equals(root.getUUID("UUID"))
                || !operation.toString().equals(root.getCompound("NeoForgeData").getString(MARKER))
                || !root.contains("Inventory", Tag.TAG_LIST)) return false;

        if (!(root.get("Inventory") instanceof ListTag inventory)
                || !inventory.isEmpty() && inventory.getElementType() != Tag.TAG_COMPOUND) return false;
        CompoundTag selected = null;
        for (int i = 0; i < inventory.size(); i++) {
            var item = inventory.getCompound(i);
            if (!item.contains("Slot", Tag.TAG_BYTE)) return false;
            if (item.getByte("Slot") != slot) continue;
            if (selected != null) return false;
            selected = item.copy();
            selected.remove("Slot");
        }
        return Objects.equals(expectedItem, selected);
    }
}
