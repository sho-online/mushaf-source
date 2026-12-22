package com.mushaf.reader.core;

public final class MushafCore {
    private MushafCore() {}
    public static native long open(String dataRoot);
    public static native String call(long h, String method, String path, String body);
    public static native void close(long h);
    public static native String version();
}
