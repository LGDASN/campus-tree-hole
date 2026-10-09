package com.campus.treehole.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.support.TestPropertySourceUtils;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 测试专用上传目录（{@code treehole.upload.dir} 覆盖为 JVM 临时目录下的独立目录）。
 *
 * <p><b>⭐ 为什么需要它（本项目实际踩过的问题）</b>：
 * 上传测试会真的往磁盘写文件。若指向配置里的 {@code ./uploads}，
 * 就会把测试图片**混进开发/演示目录** —— 实测曾在 {@code backend/uploads} 里留下 20 个测试文件。
 *
 * <p>更严重的是：<b>"靠测试代码事后清理"本质上不可靠</b>。
 * 清理写在 {@code @AfterEach} 里，只对"测试正常走完"的路径有效；
 * 断言失败、超时、进程被杀时文件都会残留。而残留物会与真实数据混在一起，
 * 让人分不清"这是测试垃圾还是用户上传"。
 *
 * <p><b>正确做法是让测试根本不碰真实目录</b>：用独立目录，整个测试 JVM 结束后删除。
 * 这样"清理"不再依赖任何单个测试的行为。
 *
 * <p><b>实现方式</b>：{@link ContextConfiguration} + {@link TestUploadDirInitializer}，
 * 在 Spring 容器启动<b>之前</b>把 {@code treehole.upload.dir} 注入 Environment。
 * 这样 {@code UploadProperties} 的 {@code @PostConstruct} 与
 * {@code WebConfig.addResourceHandlers()} 读到的都是临时目录，
 * 与真实启动路径完全一致（不改变任何生产代码）。
 *
 * <p><b>用法</b>：在测试类上加 {@code @TestUploadDir} 即可，无需其他改动。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@ContextConfiguration(initializers = TestUploadDir.UploadDirInitializer.class)
public @interface TestUploadDir {

    /**
     * 初始化器：创建临时目录并注入 {@code treehole.upload.dir}。
     *
     * <p>用 {@code static} 字段缓存目录，保证同一个 JVM 内多次创建上下文复用同一目录；
     * 用 shutdown hook 在整个测试 JVM 退出时统一删除 ——
     * <b>目录生命周期绑定到 JVM 而不是某个测试类</b>，这是"不残留"的关键。
     *
     * <p><b>⚠️ 类名不能叫 {@code TestUploadDirInitializer}</b>：
     * Java 的遮蔽规则下，嵌套类型名与外围注解名相同时，
     * 注解属性里的 {@code TestUploadDirInitializer.class} 会解析失败（编译不过）。
     * 因此这里用 {@code UploadDirInitializer}。
     */
    class UploadDirInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        private static Path tempDir;

        private static synchronized Path dir() {
            if (tempDir == null) {
                try {
                    tempDir = Files.createTempDirectory("treehole-test-uploads-");
                    Path captured = tempDir;
                    Runtime.getRuntime().addShutdownHook(new Thread(() -> deleteRecursively(captured)));
                } catch (Exception e) {
                    throw new IllegalStateException("无法创建测试上传临时目录", e);
                }
            }
            return tempDir;
        }

        @Override
        public void initialize(ConfigurableApplicationContext ctx) {
            // 用正斜杠，避免 Windows 反斜杠被当作 properties 的转义字符
            String dir = dir().toAbsolutePath().toString().replace('\\', '/');
            TestPropertySourceUtils.addInlinedPropertiesToEnvironment(ctx,
                    "treehole.upload.dir=" + dir);
        }

        private static void deleteRecursively(Path root) {
            try (var paths = Files.walk(root)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (Exception ignored) {
                        // 临时目录清理失败不影响测试结论
                    }
                });
            } catch (Exception ignored) {
                // 同上
            }
        }
    }
}
