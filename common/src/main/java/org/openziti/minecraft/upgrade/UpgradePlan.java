package org.openziti.minecraft.upgrade;

/**
 * What a start does about the 0.4.x to 0.5.0 upgrade, decided from facts read off the files and nothing else, so each
 * case can be tested without a game folder. {@link Upgrade#before} reads the facts, asks {@link #decide}, then does
 * what the answer says.
 */
enum UpgradePlan {
    /** A done marker is here and the config is in the 0.5.0 format: leave everything. */
    ALREADY_CURRENT,
    /** No 0.4.x config and no backup to finish from: record that there was nothing to upgrade. */
    NOTHING_TO_UPGRADE,
    /** An earlier try stopped part way: reuse its backup, then finish the files. */
    FINISH_EARLIER_TRY,
    /** A 0.4.x config with no usable earlier backup (or put back from one): back up first, then upgrade. */
    UPGRADE_WITH_NEW_BACKUP;

    /**
     * @param legacy         the config holds only 0.4.x keys
     * @param marked         upgrade.json says done (not "upgrading")
     * @param hasBackup      a complete backup from an earlier try exists
     * @param sameAsBackup   the config is byte-for-byte the 0.4.x copy that backup holds
     */
    static UpgradePlan decide(boolean legacy, boolean marked, boolean hasBackup, boolean sameAsBackup) {
        if (!legacy && marked) return ALREADY_CURRENT;
        if (!legacy && !hasBackup) return NOTHING_TO_UPGRADE;
        // The config is already 0.5.0 beside a complete backup and no marker (that try wrote the config and stopped),
        // or it is still 0.4.x and identical to what that backup holds.
        if (!legacy || (hasBackup && sameAsBackup)) return FINISH_EARLIER_TRY;
        return UPGRADE_WITH_NEW_BACKUP;
    }
}
