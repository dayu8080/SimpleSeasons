package com.customseasons;

public enum Season {
    SPRING,
    SUMMER,
    AUTUMN,
    WINTER;

    public Season next() {
        Season[] values = values();
        return values[(this.ordinal() + 1) % values.length];
    }

    public String displayName() {
        switch (this) {
            case SPRING: return "Весна";
            case SUMMER: return "Лето";
            case AUTUMN: return "Осень";
            case WINTER: return "Зима";
            default: return name();
        }
    }
}
