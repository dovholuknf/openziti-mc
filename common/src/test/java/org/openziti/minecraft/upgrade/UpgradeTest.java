package org.openziti.minecraft.upgrade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpgradeTest {
    @Test
    void planFollowsTheFiles() {
        //                                       legacy marked backup same
        assertEquals(UpgradePlan.ALREADY_CURRENT, UpgradePlan.decide(false, true, false, false));
        assertEquals(UpgradePlan.NOTHING_TO_UPGRADE, UpgradePlan.decide(false, false, false, false));
        assertEquals(UpgradePlan.FINISH_EARLIER_TRY, UpgradePlan.decide(false, false, true, false));
        assertEquals(UpgradePlan.FINISH_EARLIER_TRY, UpgradePlan.decide(true, false, true, true));
        assertEquals(UpgradePlan.UPGRADE_WITH_NEW_BACKUP, UpgradePlan.decide(true, false, false, false));
        assertEquals(UpgradePlan.UPGRADE_WITH_NEW_BACKUP, UpgradePlan.decide(true, true, true, false));
    }

    @Test
    void serverListTagsOnlyServiceNamesAndOnlyOnce(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("servers.dat");
        Files.write(file, serversDat("play.example.net", "my-service"));

        assertEquals(1, ServerListFile.tagOpenZitiEntries(file));
        assertTrue(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains("openziti"));
        assertEquals(0, ServerListFile.tagOpenZitiEntries(file));
    }

    /** A servers.dat in the shape Minecraft writes: a root compound holding a list of {name, ip} compounds. */
    private static byte[] serversDat(String... ips) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(buf)) {
            out.writeByte(10);
            out.writeUTF("");
            out.writeByte(9);
            out.writeUTF("servers");
            out.writeByte(10);
            out.writeInt(ips.length);
            for (String ip : ips) {
                out.writeByte(8);
                out.writeUTF("name");
                out.writeUTF(ip);
                out.writeByte(8);
                out.writeUTF("ip");
                out.writeUTF(ip);
                out.writeByte(0);
            }
            out.writeByte(0);
        }
        return buf.toByteArray();
    }
}
