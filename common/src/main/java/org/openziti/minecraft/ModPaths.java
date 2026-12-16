package org.openziti.minecraft;

import java.nio.file.Path;
import java.nio.file.Paths;

/** Where the mod keeps its files. The game folder and its config folder come from Fabric Loader. */
public final class ModPaths {

    private ModPaths() {}

    /** The game's {@code config} folder. Without Fabric Loader (a unit test) the folder named config in the working directory. */
    public static Path configDir() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir();
        } catch (Exception | LinkageError t) {
            return Paths.get("config");
        }
    }

    /** The game folder. Without Fabric Loader the working directory. */
    public static Path gameDir() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir();
        } catch (Exception | LinkageError t) {
            return Paths.get("");
        }
    }

    /** {@code config/openziti}: identities, the zrok2 ledger, backups. */
    public static Path modDir() {
        return configDir().resolve(ZitiMc.MOD_ID);
    }
}
