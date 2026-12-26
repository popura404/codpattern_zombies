package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesMap;
import com.phasetranscrystal.fpsmatch.common.item.tool.ToolInteractionHit;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.function.Consumer;

/** Server-only adapter. No expanded host types in the original 0.11.0b loading path. */
public interface ZombiesToolBridge {
    BlockPos capture(ServerPlayer player, ItemStack stack, ToolInteractionHit hit, boolean first);
    String create(ServerPlayer player, ItemStack stack, ZombiesDeployDraft draft, Consumer<String> done);
    String save(ServerPlayer player, ZombiesMap map, String revision, ZombiesMapObjects objects,
                List<Integer> survivorIndices, Consumer<String> done);
    void clear(ServerPlayer player);
}
