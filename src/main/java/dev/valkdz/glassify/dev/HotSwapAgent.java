package dev.valkdz.glassify.dev;

import java.lang.instrument.Instrumentation;

/**
 * TEMPORARY development helper, see {@link HotSwap}. Loaded as a Java agent into the running game (by the system
 * class loader, not Fabric's), it only hands the Instrumentation over through the system properties.
 */
public final class HotSwapAgent {
    static final String PROPERTY = "glassify.hotswap.instrumentation";

    private HotSwapAgent() {
    }

    public static void agentmain(String args, Instrumentation instrumentation) {
        System.getProperties().put(PROPERTY, instrumentation);
    }
}
