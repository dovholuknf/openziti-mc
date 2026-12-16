package org.openziti.minecraft;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The mod's logger, in a class of its own so a package can log without depending on {@link ZitiMc}. */
public final class ModLog {

    public static final Logger LOG = LoggerFactory.getLogger("ziti-minecraft");

    private ModLog() {}
}
