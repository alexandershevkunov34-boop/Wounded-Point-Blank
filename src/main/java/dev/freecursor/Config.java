package dev.freecursor;

/** Настройки: поменяйте числа и пересоберите мод. */
public final class Config {
    public static final double CURSOR_SPEED = 1.0;     // скорость курсора
    // свободная зона в центре: расстояние от середины экрана в долях (0.5 = самый край)
    public static final double DEAD_X = 0.14;          // дальше по горизонтали камера поворачивается
    public static final double DEAD_Y = 0.18;          // то же по вертикали
    public static final double EDGE_YAW_SPEED = 170;   // градусов в секунду у самого края
    public static final double EDGE_PITCH_SPEED = 110;
    // поворот на колесике, как стиком геймпада
    public static final double STICK_RADIUS = 0.18;    // ход мыши до полного отклонения (доля ширины)
    public static final double STICK_YAW_SPEED = 210;
    public static final double STICK_PITCH_SPEED = 130;
    public static final double TURN_SMOOTH = 8;        // разгон и торможение камеры: меньше = плавнее
    public static final double CURSOR_FADE = 9;        // скорость исчезновения курсора в прицеле
    public static final float HAND_AIM = 0.75f;        // насколько рука доворачивается за курсором
    public static final float HAND_SHIFT_X = 0.30f;    // смещение руки по горизонтали
    public static final float HAND_SHIFT_Y = 0.12f;    // смещение руки по вертикали
    public static final float HAND_SMOOTH = 14f;       // больше = рука быстрее догоняет курсор

    public static final float GUN_RAISE = -0.05f;     // высота оружия Point Blank (меньше = ниже)
    public static final float GUN_AIM = 1.0f;         // доворот оружия за курсором

    public static final double RECOIL_GUN = 0.4;    // сила отдачи модели оружия (1.0 = как в Point Blank)
    public static final double RECOIL_CAMERA = 0.5; // сила подброса камеры

    private Config() {}
}
