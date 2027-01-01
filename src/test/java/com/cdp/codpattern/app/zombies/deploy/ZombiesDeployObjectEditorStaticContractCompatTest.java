package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.*;
import com.cdp.codpattern.app.zombies.deploy.v2.ZombiesDeploymentModule;
import java.nio.file.*;
import java.util.*;

public final class ZombiesDeployObjectEditorStaticContractCompatTest {
    public static void main(String[] args) throws Exception {
        var provider = ZombiesDeploymentModule.providers().get(0);
        var schema = provider.descriptor();
        if (!schema.mode().equals("zombies") || !schema.create() || !schema.resize()
                || provider.resources().orElseThrow().managementLayout().isEmpty())
            throw new AssertionError("required create, resize and management support");
        var layers = schema.layers().stream().map(layer -> layer.id()).toList();
        if (!layers.equals(List.of("initialSpawns","zombieSpawns","barriers","weaponWalls","ammoBoxes",
                "armorStations","powerSwitch","sodaMachines","ultimateMachines","mysteryBoxes")))
            throw new AssertionError(layers);
        for (var layer : schema.layers()) {
            var expected = EnumSet.of(Action.ADD,Action.EDIT,Action.MOVE,Action.DELETE,Action.CLEAR);
            boolean point = layer.shape()==Shape.POINT;
            if (point) expected.add(Action.ROTATE);
            if (layer.section().equals("facilities")) expected.add(Action.REPAIR);
            if (!layer.actions().equals(expected) || layer.scope() != Scope.GLOBAL
                    || layer.cardinality() != (layer.id().equals("powerSwitch") ? Cardinality.SINGLE : Cardinality.MANY)
                    || layer.anchors().values().stream().anyMatch(p -> p != (point ? Pick.STANDING : Pick.ADJACENT)))
                throw new AssertionError("layer contract " + layer);
        }
        var source = Path.of("src/main/java/com/cdp/codpattern");
        var module = source.resolve("app/zombies");
        var edit = Files.readString(module.resolve("deploy/v2/ZombiesEdit.java"));
        var startup = Files.readString(source.resolve("compat/fpsmatch/map/zombies/ZombiesMap.java"));
        var facilities = Files.readString(module.resolve("deploy/v2/ZombiesFacilities.java"));
        var service = Files.readString(module.resolve("service/ZombiesPurchasableBlockService.java"));
        for (String token : List.of("validateInput(","ZombiesObjectOccupancy.firstConflict(","rules.bindingIssues(",
                "ZombiesMapValidator.validWeaponLevel(","original.raw().deepCopy()","DEFERRED.contains(code)"))
            if (!edit.contains(token)) throw new AssertionError("writer or validator missing " + token);
        if (!startup.contains("ZombiesObjectOccupancy.firstConflict(")
                || !startup.contains("ZombiesPurchasableBlockService.matches(") || !startup.contains("DeploymentPicking.standing("))
            throw new AssertionError("startup preflight");
        if (!facilities.contains("placements(base.elements())") || !facilities.contains("placements(candidate.elements())"))
            throw new AssertionError("resource plans require both snapshots");
        for (String file : List.of(facilities,service,edit))
            for (String forbidden : List.of("setBlock(","setBlockAndUpdate(","ensureMissingObjects(",".synchronize(","FPSMCore.getInstance()"))
                if (file.contains(forbidden)) throw new AssertionError("bypassed transaction " + forbidden);
        try (var walk = Files.walk(Path.of("src/main/java"))) {
            for (Path file : walk.filter(path -> path.toString().endsWith(".java")).toList()) {
                String content = Files.readString(file);
                for (String retired : List.of("ZombiesDeployTool","ZombiesDeployDraft","ZombiesDeployPreview",
                        "ZombiesDeploySessionOverlay","ZombiesNetworkPacketContributor","ZombiesHeldToolPreviewContributor",
                        "zombies_deploy_tool","ZombiesBoundTool","ZombiesDeployObjectEditor"))
                    if (content.contains(retired)) throw new AssertionError(file+" resurrects "+retired);
            }
        }
        System.out.println("PASS descriptor actions, cardinality, validator, managed world changes and retired paths");
    }
}
