import org.spongepowered.asm.mixin.refmap.ReferenceMapper;

import java.io.FileReader;

/**
 * refmap 校验探针 —— 手写 refmap 时用它代替「打包 + 开游戏」的盲测。
 * <p>
 * 背景：dev 环境（ForgeGradle userdev）运行期用的是官方名，Mixin 还会按
 * {@code mixin.env.remapRefMap} 把 refmap 里的 SRG 名反向翻译回官方名，
 * <b>所以 refmap 写错在 dev 里完全看不出来</b>，只在正式包里炸
 * （典型症状：{@code Critical injection failure ... failed injection check, (0/1) succeeded}）。
 * <p>
 * 用法（Windows / Git Bash，jar 路径按本机 gradle 缓存实际位置替换）：
 * <pre>
 * CP=".../mixin-0.8.5.jar;.../gson-2.10.1.jar;.../guava-32.1.2-jre.jar;.../asm-9.7.jar"
 * javac -proc:none -cp "$CP" -d out tools/RefmapProbe.java     # -proc:none 必须，否则 mixin 自带 AP 会抢跑
 * java -cp "out;$CP" RefmapProbe src1201/resources/enik_zombietide.refmap.json
 * </pre>
 * 判定标准：每条的 {@code remap(ref)} 必须返回 {@code Lowner;m_xxxxx_(...)} 这种 SRG 形态；
 * 返回原样（官方名）说明该条目没命中——@At 的 target 用的是<b>完整引用串</b>做 key，
 * 只写方法名是不够的。
 */
public final class RefmapProbe {

    private static final String MIXIN = "com/enik/zombietide/mixin/ZombieConversionMixin";

    private static final String CONVERT_TO =
            "Lnet/minecraft/world/entity/monster/Zombie;convertTo(Lnet/minecraft/world/entity/EntityType;Z)Lnet/minecraft/world/entity/Mob;";

    private static final String CONVERT_TO_TYPE =
            "Lnet/minecraft/world/entity/monster/Zombie;convertToZombieType(Lnet/minecraft/world/entity/EntityType;)V";

    private static final String SUN =
            "Lnet/minecraft/world/entity/monster/Zombie;isSunSensitive()Z";

    private static final String SKY =
            "Lnet/minecraft/client/renderer/LevelRenderer;renderSky(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V";

    public static void main(String[] a) throws Exception {
        ReferenceMapper m = ReferenceMapper.read(new FileReader(a[0]), a[0]);
        show(m, "convertTo", CONVERT_TO, MIXIN);
        show(m, "convertToZombieType", CONVERT_TO_TYPE, MIXIN);
        show(m, "isSunSensitive", SUN, "com/enik/zombietide/mixin/DaylightBurnMixin");
        show(m, "renderSky", SKY, "com/enik/zombietide/mixin/BloodMoonMixin");
        System.out.println("setShaderTexture -> " + m.remap("com/enik/zombietide/mixin/BloodMoonMixin",
                "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V"));
        System.out.println("level(@Shadow 字段) -> " + m.remap("com/enik/zombietide/mixin/BloodMoonMixin", "level"));
    }

    private static void show(ReferenceMapper m, String shortName, String ref, String ctx) {
        System.out.println("== " + shortName);
        System.out.println("   remap(short) = " + m.remap(ctx, shortName));
        System.out.println("   remap(ref)   = " + m.remap(ctx, ref));
    }
}
