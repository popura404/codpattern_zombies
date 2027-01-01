package com.cdp.codpattern.app.zombies.service;

import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.common.block.CodPatternBlockRegister;
import com.cdp.codpattern.common.block.ZombiesBoxInteractionBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Read-only startup check. Only a host transaction may place, move, remove or repair a facility. */
public final class ZombiesPurchasableBlockService {
    private ZombiesPurchasableBlockService() {
    }

    public record Placement(
            String objectType,
            String objectId,
            ResourceKey<Level> dimension,
            BlockPos pos,
            Block block,
            Direction facing
    ) {
        public Placement {
            Objects.requireNonNull(dimension, "Purchase point dimension");
            pos = Objects.requireNonNull(pos, "Purchase point position").immutable();
            Objects.requireNonNull(block, "Purchase point block");
            facing = facing == null ? Direction.NORTH : facing;
        }
    }

    public static List<Placement> placements(ZombiesMapObjects objects) {
        ZombiesMapObjects resolved = objects == null ? ZombiesMapObjects.EMPTY : objects;
        List<Placement> placements = new ArrayList<>();
        resolved.weaponWalls().forEach(object -> placements.add(new Placement(
                "weapon_wall", object.objectId(), object.dimension(), object.pos(),
                CodPatternBlockRegister.ZOMBIES_WEAPON_WALL_BOX.get(), object.facing())));
        resolved.ammoBoxes().forEach(object -> placements.add(new Placement(
                "ammo_box", object.objectId(), object.dimension(), object.pos(),
                CodPatternBlockRegister.ZOMBIES_AMMO_BOX.get(), object.facing())));
        resolved.armorStations().forEach(object -> placements.add(new Placement(
                "armor_station", object.objectId(), object.dimension(), object.pos(),
                CodPatternBlockRegister.ZOMBIES_ARMOR_STATION_BOX.get(), object.facing())));
        resolved.powerSwitch().ifPresent(object -> placements.add(new Placement(
                "power_switch", object.objectId(), object.dimension(), object.pos(),
                CodPatternBlockRegister.ZOMBIES_POWER_SWITCH.get(), object.facing())));
        resolved.sodaMachines().forEach(object -> placements.add(new Placement(
                "soda_machine", object.objectId(), object.dimension(), object.pos(),
                CodPatternBlockRegister.ZOMBIES_SODA_MACHINE_BOX.get(), object.facing())));
        resolved.ultimateMachines().forEach(object -> placements.add(new Placement(
                "ultimate_machine", object.objectId(), object.dimension(), object.pos(),
                CodPatternBlockRegister.ZOMBIES_ULTIMATE_MACHINE_BOX.get(), object.facing())));
        resolved.mysteryBoxes().forEach(object -> placements.add(new Placement(
                "mystery_box", object.objectId(), object.dimension(), object.pos(),
                CodPatternBlockRegister.ZOMBIES_MYSTERY_BOX.get(), object.facing())));
        return List.copyOf(placements);
    }

    public static boolean matches(ServerLevel level, Placement placement) {
        var pos = placement.pos();
        if (level == null || !level.dimension().equals(placement.dimension()) || !level.isInWorldBounds(pos)
                || !level.getWorldBorder().isWithinBounds(pos)) return false;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return false;
        BlockState state = chunk.getBlockState(pos);
        return state.is(placement.block()) && state.hasProperty(ZombiesBoxInteractionBlock.FACING)
                && state.getValue(ZombiesBoxInteractionBlock.FACING) == placement.facing();
    }
}
