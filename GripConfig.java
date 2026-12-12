package com.example.irgrip;

import net.minecraftforge.common.ForgeConfigSpec;

public final class GripConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.DoubleValue REACH;
    public static final ForgeConfigSpec.BooleanValue LENIENT;
    public static final ForgeConfigSpec.DoubleValue MAX_SPEED_KMH;
    public static final ForgeConfigSpec.DoubleValue RELEASE_INERTIA;
    public static final ForgeConfigSpec.DoubleValue SWAY;
    public static final ForgeConfigSpec.BooleanValue PREVENT_LIFT;
    public static final ForgeConfigSpec.BooleanValue INVERT_YAW;
    public static final ForgeConfigSpec.DoubleValue FALLBACK_HALF_LENGTH;
    public static final ForgeConfigSpec.DoubleValue FALLBACK_HALF_WIDTH;
    public static final ForgeConfigSpec.DoubleValue FALLBACK_HEIGHT;
    public static final ForgeConfigSpec.BooleanValue FALLBACK_LENGTH_ALONG_X;
    public static final ForgeConfigSpec.BooleanValue DEBUG;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("grip");
        REACH = b.comment("Дальность руки (блоки)").defineInRange("reach", 4.5, 1.0, 12.0);
        LENIENT = b.comment("Если прицел не попал в вагон, хватать ближайшую точку вагона в пределах дальности")
                .define("lenientGrab", true);
        MAX_SPEED_KMH = b.comment("Скорость, выше которой срывает с поезда (км/ч). 0 = не срывает")
                .defineInRange("maxGripSpeedKmh", 0.0, 0.0, 500.0);
        RELEASE_INERTIA = b.comment("Сколько скорости поезда игрок сохраняет при отпускании (0..1.5)")
                .defineInRange("releaseInertia", 1.0, 0.0, 1.5);
        SWAY = b.comment("Амплитуда раскачки на ходу (блоки). 0 = выключено (чистый кадр)")
                .defineInRange("sway", 0.0, 0.0, 1.0);
        b.pop();

        b.push("antiLift");
        PREVENT_LIFT = b.comment("Не давать движущемуся вагону поднимать игрока вдоль борта, когда он не цепляется")
                .define("preventLift", true);
        b.pop();

        b.push("compat");
        INVERT_YAW = b.comment("Включи, если на поворотах игрока уносит не туда (знак поворота вагона)")
                .define("invertYaw", false);
        FALLBACK_HALF_LENGTH = b.comment("Запасной хитбокс вагона, если у сущности маленький bounding box: полудлина")
                .defineInRange("fallbackHalfLength", 8.0, 1.0, 40.0);
        FALLBACK_HALF_WIDTH = b.defineInRange("fallbackHalfWidth", 1.6, 0.5, 6.0);
        FALLBACK_HEIGHT = b.defineInRange("fallbackHeight", 4.5, 1.0, 10.0);
        FALLBACK_LENGTH_ALONG_X = b.comment("Длина вагона вдоль локальной оси X (по умолчанию вдоль Z)")
                .define("fallbackLengthAlongX", false);
        DEBUG = b.comment("Показывать отладочную строку над хотбаром").define("debug", false);
        b.pop();

        SPEC = b.build();
    }

    private GripConfig() {}
}
