package dev.valkdz.glassify.dev;

import java.lang.instrument.Instrumentation;

public final class HotSwapAgent {
    static final String PROPERTY = "glassify.hotswap.instrumentation";

    private HotSwapAgent() {
    }

    public static void agentmain(String args, Instrumentation instrumentation) {
        System.getProperties().put(PROPERTY, instrumentation);
    }
}
