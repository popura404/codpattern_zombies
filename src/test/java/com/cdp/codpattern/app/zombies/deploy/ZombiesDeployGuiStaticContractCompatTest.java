package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.zombies.deploy.v2.ZombiesDeploymentModule;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

public final class ZombiesDeployGuiStaticContractCompatTest {
    private static final String PREFIX = "deployment.codpattern_zombies.zombies.";
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:\\d+\\$)?[sdif]");
    private static final Path JAVA = Path.of("src/main/java/com/cdp/codpattern/app/zombies");
    private static final Path RESOURCES = Path.of("src/main/resources/assets/codpattern_zombies");

    public static void main(String[] args) throws IOException {
        var schema = ZombiesDeploymentModule.providers().get(0).descriptor();
        var required = new TreeSet<>(List.of("error.invalid","error.binding","error.binding_entry",
                "error.barrier_height","error.barrier_length","error.barrier_plane","error.spawn_group","error.price","error.occupied"));
        for (var layer : schema.layers()) {
            required.add(layer.id());
            required.add(layer.section());
            required.addAll(layer.keys());
            required.addAll(layer.anchors().keySet());
            for (var field : layer.fields()) {
                required.add(field.id());
                required.addAll(field.options());
            }
        }
        Map<String,List<String>> reference = null;
        for (String locale : List.of("zh_cn","zh_tw","ja_jp","en_us")) {
            String json = Files.readString(RESOURCES.resolve("lang/" + locale + ".json"));
            var entries = JsonParser.parseString(json).getAsJsonObject();
            var keys = new TreeMap<String,List<String>>();
            entries.entrySet().forEach(entry -> {
                var key = entry.getKey();
                if (key.contains("zombies_deploy_tool") || key.contains(".zombies.deploy."))
                    throw new AssertionError(locale+" obsolete "+key);
                if (key.startsWith(PREFIX)) {
                    String value = entry.getValue().getAsString();
                    if (value.isBlank() || value.contains("\ufffd") || value.equals(key))
                        throw new AssertionError(locale+" empty or unreadable "+key);
                    keys.put(key.substring(PREFIX.length()),
                            PLACEHOLDER.matcher(value).results().map(m -> m.group()).sorted().toList());
                }
            });
            if (!keys.keySet().containsAll(required)) {
                var missing = new TreeSet<>(required);
                missing.removeAll(keys.keySet());
                throw new AssertionError(locale + " missing " + missing);
            }
            if (reference != null && !reference.equals(keys)) throw new AssertionError(locale+" keys or placeholders");
            reference = keys;
            if (!keys.get("error.occupied").equals(List.of("%s")) || !keys.get("error.invalid").equals(List.of("%s")))
                throw new AssertionError(locale+" expected diagnostic argument");
            if (!keys.get("error.binding").equals(List.of("%s"))
                    || !keys.get("error.binding_entry").equals(List.of("%s","%s"))
                    || !keys.get("error.barrier_height").equals(List.of("%s","%s"))
                    || !keys.get("error.barrier_length").equals(List.of("%s"))
                    || !keys.get("error.barrier_plane").isEmpty())
                throw new AssertionError(locale+" barrier diagnostics and arguments");
            if (!entries.has("gui.codpattern.zombies.barrier_rules.unconfigured")) throw new AssertionError(locale+" gameplay hint");
        }
        var preview = Files.readString(JAVA.resolve("deploy/v2/ZombiesFacilityComponent.java"));
        for (var token : List.of("DeploymentComponents.register(","!selected || rect == null","anchors.get(\"pos\")",
                "ZombiesFacilities.material(","BlockStateProperties.HORIZONTAL_FACING","pose.pushPose()","finally","pose.popPose()"))
            if (!preview.contains(token)) throw new AssertionError("missing preview contract " + token);
        if (preview.contains("setScreen(") || preview.contains("setBlock(") || preview.contains("ServerPlayer"))
            throw new AssertionError("screen or world mutation in rendering");
        var bootstrap = Files.readString(JAVA.resolve("bootstrap/ZombiesClientBootstrap.java"));
        if (!bootstrap.contains("ZombiesDeploymentModule.installClient()")) throw new AssertionError("component registration");
        try (var files = Files.walk(RESOURCES)) {
            if (files.anyMatch(file -> file.getFileName().toString().contains("zombies_deploy_tool")))
                throw new AssertionError("retired item model/texture");
        }
        System.out.println("PASS four locales x " + reference.size() + " deployment keys, format arguments and selected preview");
    }

    public static void mainSourceContracts(Path mainSourceRoot) throws IOException {
        var source = mainSourceRoot.resolve("src/main/java/com/cdp/codpattern/client/gui/map/deploy");
        if (!Files.readString(source.resolve("DeploymentComponents.java")).contains("!supports(layer)"))
            throw new AssertionError("missing component must prevent editing");
        var draft = Files.readString(source.resolve("ElementDraft.java"));
        for (String token : List.of("canUndo()","canRedo()","boolean discard()","boolean submitting(","DeploymentDeltaWire"))
            if (!draft.contains(token)) throw new AssertionError("workbench history " + token);
    }
}
