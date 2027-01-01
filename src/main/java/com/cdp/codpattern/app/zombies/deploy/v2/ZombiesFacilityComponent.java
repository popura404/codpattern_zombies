package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Layer;
import com.cdp.codpattern.client.gui.map.deploy.DeploymentComponents;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Consumer;

final class ZombiesFacilityComponent implements DeploymentComponents.Component {
    static void install() {
        DeploymentComponents.register(ResourceLocation.parse(ZombiesDeployment.COMPONENT), new ZombiesFacilityComponent());
    }

    private static int facing(Element e) {
        return ZombiesDeployment.FACING.indexOf(e.fields().getOrDefault("facing", List.of("north")).get(0));
    }

    @Override public boolean edit(Layer layer, Element e, Consumer<Map<String,List<String>>> accept) {
        var fields = new LinkedHashMap<>(e.fields());
        fields.put("facing", List.of(ZombiesDeployment.FACING.get((facing(e) + 1) % 4)));
        accept.accept(fields);
        return true;
    }

    // The preview uses the same registered state as the resource plan. It lives only in the
    // workbench's projected layer, without temporary blocks or retained player/level references.
    private static void preview(Layer layer, GuiGraphics graphics, int x, int y, int direction) {
        var block = ForgeRegistries.BLOCKS.getValue(ZombiesFacilities.material(layer.id()));
        if (block == null || direction < 0) return;
        var state = block.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,
                Direction.byName(ZombiesDeployment.FACING.get(direction)));
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(x, y, 80);
            pose.scale(10, -10, 10);
            pose.mulPose(Axis.XP.rotationDegrees(30));
            pose.mulPose(Axis.YP.rotationDegrees(135));
            pose.translate(-.5, -.5, -.5);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(state, pose, graphics.bufferSource(),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            graphics.flush();
        } finally {
            pose.popPose();
        }
    }

    // North-up compass, fixed size even for a large projected interaction volume.
    @Override public boolean render(Layer layer, Element e, GuiGraphics g, Map<String,Rect2i> anchors, boolean selected) {
        Rect2i rect = anchors.get("pos");
        if (!selected || rect == null) return false;
        int x = rect.getX() + rect.getWidth() / 2;
        int y = rect.getY() - 10;
        int direction = facing(e);
        preview(layer, g, x + 16, y, direction);
        int dx = direction == 1 ? 1 : direction == 3 ? -1 : 0;
        int dy = direction == 0 ? -1 : direction == 2 ? 1 : 0;
        g.fill(x - 6, y - 6, x + 7, y + 7, 0xc0141f26);
        g.fill(x - 1, y - 6, x + 2, y - 5, 0xfff56158);
        for (int i = 0; i <= 4; ++i) {
            int u = x + i * dx, v = y + i * dy;
            g.fill(u - 1, v - 1, u + 2, v + 2, 0xff77efc3);
        }
        return false;
    }
}
