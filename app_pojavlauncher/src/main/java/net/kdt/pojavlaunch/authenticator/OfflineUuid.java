package net.kdt.pojavlaunch.authenticator;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class OfflineUuid {
    private OfflineUuid() {}

    /** Same UUID (v3) that offline-mode servers derive from a player name. */
    public static UUID fromUsername(String username) {
        return UUID.nameUUIDFromBytes(
                ("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
    }
}
