package harness;

import net.fabricmc.loader.impl.game.GameProvider;
import net.fabricmc.loader.impl.game.patch.GameTransformer;
import net.fabricmc.loader.impl.launch.FabricLauncher;
import net.fabricmc.loader.impl.util.Arguments;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Minimal {@link GameProvider} so Fabric Loader can be booted in a headless JVM with
 * {@code -Dfabric.skipMcProvider=true} and still run the mixin config in this harness.
 *
 * <p>This is only used by {@code scratch/mixin-harness/run.sh} to prove that the mod's
 * {@code CameraMixin} applies to the real {@code net.minecraft.client.Camera} class. It is not
 * shipped in the mod jar.</p>
 */
public class HarnessGameProvider implements GameProvider {

    private static final Arguments ARGS = new Arguments();
    private static final Path CWD = Paths.get(".").toAbsolutePath().normalize();
    private static final GameTransformer TRANSFORMER = new GameTransformer();
    private static final Collection<BuiltinMod> BUILTIN_MODS = Collections.emptyList();
    private static final Set<BuiltinTransform> TRANSFORMS = Collections.emptySet();

    @Override
    public String getGameId() {
        return "respect-mixin-harness";
    }

    @Override
    public String getGameName() {
        return "Respect Mixin Harness";
    }

    @Override
    public String getRawGameVersion() {
        return "0";
    }

    @Override
    public String getNormalizedGameVersion() {
        return "0";
    }

    @Override
    public Collection<BuiltinMod> getBuiltinMods() {
        return BUILTIN_MODS;
    }

    @Override
    public String getEntrypoint() {
        return "harness.MixinApplyHarness";
    }

    @Override
    public Path getLaunchDirectory() {
        return CWD;
    }

    @Override
    public boolean requiresUrlClassLoader() {
        return false;
    }

    @Override
    public Set<BuiltinTransform> getBuiltinTransforms(String className) {
        return TRANSFORMS;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public boolean locateGame(FabricLauncher launcher, String[] args) {
        ARGS.parse(args);
        return true;
    }

    @Override
    public void initialize(FabricLauncher launcher) {
        // Populates the internal patch map; with no patches registered transform() is a no-op.
        TRANSFORMER.locateEntrypoints(launcher, Collections.emptyList());

        // Mirror what MinecraftGameProvider normally does: expose the plain classpath to Knot as
        // "valid parent" sources and hand Knot the game jar itself so it loads (and therefore
        // mixin-transforms) Minecraft classes instead of blindly delegating to the app loader.
        List<Path> parentPaths = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path", "").split(java.io.File.pathSeparator)) {
            if (!entry.isBlank()) parentPaths.add(Paths.get(entry));
        }
        launcher.setValidParentClassPath(parentPaths);

        String gameJar = System.getProperty("harness.gameJar", "");
        if (!gameJar.isBlank()) {
            Path jar = Paths.get(gameJar);
            if (Files.exists(jar)) {
                launcher.addToClassPath(jar);
            } else {
                System.out.println("DIAG harness.gameJar does not exist: " + jar);
            }
        }
    }

    @Override
    public GameTransformer getEntrypointTransformer() {
        return TRANSFORMER;
    }

    @Override
    public void unlockClassPath(FabricLauncher launcher) {
    }

    @Override
    public void launch(ClassLoader loader) {
        try {
            Class<?> main = Class.forName(getEntrypoint(), true, loader);
            Method method = main.getMethod("main", String[].class);
            method.invoke(null, (Object) ARGS.getExtraArgs().toArray(new String[0]));
        } catch (Throwable t) {
            throw new RuntimeException("harness launch failed", t);
        }
    }

    @Override
    public Arguments getArguments() {
        return ARGS;
    }

    @Override
    public String[] getLaunchArguments(boolean sanitize) {
        return ARGS.toArray();
    }
}
