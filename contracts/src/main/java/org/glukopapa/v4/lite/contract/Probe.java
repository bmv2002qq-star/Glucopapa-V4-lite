package org.glukopapa.v4.lite.contract;

/** G0 transport only: no clinical facts or dosing. */
public final class Probe {
    private Probe() {}
    public static final String CORE = "org.glukopapa.v4.lite.g0.core";
    public static final String M01 = "org.glukopapa.v4.lite.g0.m01";
    public static final String AUTHORITY = CORE + ".probe";
    public static final String URI = "content://" + AUTHORITY + "/marker";
    public static final String PERMISSION = CORE + ".READ_PROBE";
    public static final String META_MIN = "glukopapa.apiMin";
    public static final String META_MAX = "glukopapa.apiMax";
    public static final int API = 1;
    public static boolean compatible(int min, int max) {
        return min > 0 && max >= min && min <= API && API <= max;
    }
}
