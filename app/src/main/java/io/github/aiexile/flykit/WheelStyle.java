package io.github.aiexile.flykit;

public enum WheelStyle {
    FLYME, FLUID;

    static final String KEY = "wheelStyle";
    static final WheelStyle DEFAULT = FLUID;

    static WheelStyle read(String name) {
        for (WheelStyle style : values()) if (style.name().equals(name)) return style;
        return DEFAULT;
    }
}
