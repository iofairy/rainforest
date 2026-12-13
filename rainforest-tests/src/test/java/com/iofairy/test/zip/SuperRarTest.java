package com.iofairy.test.zip;

import com.github.junrar.UnrarCallback;
import com.github.junrar.volume.Volume;
import com.iofairy.falcon.zip.ArchiveFormat;
import com.iofairy.rainforest.zip.ac.SuperAC;
import com.iofairy.rainforest.zip.ac.SuperACs;
import com.iofairy.rainforest.zip.ac.SuperRar;
import com.iofairy.rainforest.zip.attr.RarInputProperty;
import com.iofairy.rainforest.zip.base.ZipLogLevel;
import com.iofairy.rainforest.zip.config.PasswordProvider;
import com.iofairy.rainforest.zip.config.ZipPassword;
import com.iofairy.rainforest.zip.error.SuperACException;
import org.junit.jupiter.api.Test;
import org.slf4j.bridge.SLF4JBridgeHandler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SuperRar} 端到端回归测试<br>
 * 测试样本取自 junrar 官方测试资源（RAR4/RAR5/加密/路径穿越），与 resources/zip-files/rar/ 下同名文件对应
 *
 * @author GG
 * @version 1.0
 * @date 2026/12/13
 */
public class SuperRarTest {
    static {
        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();
    }

    private static InputStream rarResource(String name) {
        return SuperRarTest.class.getResourceAsStream("/zip-files/rar/" + name);
    }

    /**
     * 完整读干流并按 UTF-8 转为字符串（必须读到 EOF，否则 zip 流式读取器无法定位下一个条目）
     */
    private static String readAll(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static List<String> unzipRar(String sample, List<SuperACs> superACs) throws Exception {
        List<String> results = new ArrayList<>();
        SuperAC.unzip(rarResource(sample), ArchiveFormat.RAR, sample, 0,
                null, null, null, null,
                (input, times, zipName, entryName) -> {
                    results.add(entryName + " => [" + readAll(input) + "]");
                    return times;
                },
                ZipLogLevel.NONE,
                superACs);
        return results;
    }

    private static List<String> unzipRar(String sample, RarInputProperty unzipInputProperty) throws Exception {
        return unzipRar(sample, Collections.singletonList(SuperRar.of(unzipInputProperty, null, null)));
    }

    /**
     * RAR4 与 RAR5 的普通压缩包均可正常解压（条目名与内容正确）
     */
    @Test
    public void unzipRar4AndRar5() throws Exception {
        List<String> expected = Arrays.asList("FILE1.TXT => [file1\r\n]", "FILE2.TXT => [file2\r\n]");
        assertEquals(expected, unzipRar("rar4.rar", Collections.singletonList(SuperRar.of())));
        assertEquals(expected, unzipRar("rar5.rar", Collections.singletonList(SuperRar.of())));
    }

    /**
     * unzipFast（省内存模式）同样可正常解压
     */
    @Test
    public void unzipFastRar5() throws Exception {
        List<String> results = new ArrayList<>();
        SuperAC.unzipFast(rarResource("rar5.rar"), ArchiveFormat.RAR, "rar5.rar", 0,
                null, null,
                (input, times, zipName, entryName, closeables) -> {
                    results.add(entryName + " => [" + readAll(input) + "]");
                    return times;
                },
                ZipLogLevel.NONE,
                Collections.singletonList(SuperRar.of()));
        assertEquals(Arrays.asList("FILE1.TXT => [file1\r\n]", "FILE2.TXT => [file2\r\n]"), results);
    }

    /**
     * 路径穿越条目（..\..\tmp\existing-file）被拦截跳过，不产生任何处理结果
     */
    @Test
    public void pathTraversalEntrySkipped() throws Exception {
        List<String> results = unzipRar("parent-dir.rar", Collections.singletonList(SuperRar.of()));
        assertTrue(results.isEmpty());
    }

    /**
     * 加密包（RAR4/RAR5，密码 junrar）：配了密码可正常解压；未配密码抛出 SuperACException 且提示密码问题
     */
    @Test
    public void passwordRar() throws Exception {
        List<SuperACs> withPassword = Collections.singletonList(
                SuperRar.of(null, null, PasswordProvider.of(ZipPassword.of("*", "junrar"))));

        List<String> r4pwd = unzipRar("rar4-password-junrar.rar", withPassword);
        assertEquals(Collections.singletonList("file1.txt => [file1\n]"), r4pwd);
        assertEquals(Collections.singletonList("file1.txt => [file1\n]"), unzipRar("rar5-password-junrar.rar", withPassword));

        SuperACException e = assertEquals2(() -> unzipRar("rar4-password-junrar.rar", Collections.singletonList(SuperRar.of())));
        assertTrue(e.getMessage().contains("未找到或未提供对应的密码"));
    }

    private static SuperACException assertEquals2(ThrowingRunnable runnable) {
        try {
            runnable.run();
            throw new AssertionError("expected SuperACException was not thrown");
        } catch (SuperACException e) {
            return e;
        } catch (Exception e) {
            throw new AssertionError("unexpected exception: " + e, e);
        }
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    /**
     * 嵌套解压：zip 内嵌 RAR，SuperRar 在处理器列表中时可解出内层条目
     */
    @Test
    public void nestedRarInsideZip() throws Exception {
        ByteArrayOutputStream rarBuf = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        try (InputStream is = rarResource("rar5.rar")) {
            while ((n = is.read(buf)) > 0) rarBuf.write(buf, 0, n);
        }
        byte[] rarBytes = rarBuf.toByteArray();

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            zos.putNextEntry(new ZipEntry("plain.txt"));
            zos.write("plain".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("nested.rar"));
            zos.write(rarBytes);
            zos.closeEntry();
        }

        List<SuperACs> acs = new ArrayList<>(SuperACs.allSupportedSuperACs());
        acs.add(SuperRar.of());

        List<String> results = new ArrayList<>();
        SuperAC.unzip(new ByteArrayInputStream(bos.toByteArray()), ArchiveFormat.ZIP, "outer.zip", -1,
                null, null, null, null,
                (input, times, zipName, entryName) -> {
                    results.add(entryName + " => [" + readAll(input) + "]");
                    return times;
                },
                ZipLogLevel.NONE,
                acs);

        assertEquals(Arrays.asList("plain.txt => [plain]", "FILE1.TXT => [file1\r\n]", "FILE2.TXT => [file2\r\n]"), results);
    }

    /**
     * {@link SuperACs#allSupportedSuperACs()} 不含 SuperRar（junrar 为 optional 依赖，默认列表不得触发其类加载）
     */
    @Test
    public void allSupportedSuperACsDoesNotContainSuperRar() {
        List<SuperACs> acs = SuperACs.allSupportedSuperACs();
        assertTrue(acs.stream().noneMatch(ac -> ac instanceof SuperRar));

        Map<ArchiveFormat, SuperACs> map = new HashMap<>();
        for (SuperACs ac : acs) {
            map.put(ac.format(), ac);
        }
        assertEquals(acs.size(), map.size());
    }

    /**
     * reZip 固定抛出 UnsupportedOperationException（RAR 压缩算法闭源，禁止实现 RAR 压缩器）；外层门面将其包装为 SuperACException
     */
    @Test
    public void reZipThrowsUnsupported() {
        SuperACException e = assertEquals2(() -> SuperAC.reZip(rarResource("rar5.rar"), ArchiveFormat.RAR, "rar5.rar", 0,
                null, null, null, null, null, null,
                (input, output, times, zipName, entryName) -> times,
                ZipLogLevel.NONE,
                Collections.singletonList(SuperRar.of())));
        assertTrue(e.getCause() instanceof UnsupportedOperationException);
    }

    /**
     * UnrarCallback 进度回调：解压过程中 volumeProgressChanged 被触发，回调值为非负且 current 不超过 total
     */
    @Test
    public void unrarCallbackReceivesProgress() throws Exception {
        final int[] calls = {0};
        final long[] last = {0, 0};
        RarInputProperty property = RarInputProperty.of().setUnrarCallback(new UnrarCallback() {
            @Override
            public boolean isNextVolumeReady(Volume nextVolume) {
                return false;
            }

            @Override
            public void volumeProgressChanged(long current, long total) {
                calls[0]++;
                last[0] = current;
                last[1] = total;
            }
        });

        List<String> results = unzipRar("rar5.rar", property);

        assertEquals(Arrays.asList("FILE1.TXT => [file1\r\n]", "FILE2.TXT => [file2\r\n]"), results);
        assertTrue(calls[0] > 0, "volumeProgressChanged should be invoked");
        assertTrue(last[0] >= 0 && last[1] >= 0, "progress values should be non-negative");
        assertTrue(last[0] <= last[1], "current should not exceed total");
    }

    /**
     * unrarCallback 为 null（默认）时行为不变，正常解压
     */
    @Test
    public void nullCallbackUnzipStillWorks() throws Exception {
        List<String> expected = Arrays.asList("FILE1.TXT => [file1\r\n]", "FILE2.TXT => [file2\r\n]");
        assertEquals(expected, unzipRar("rar5.rar", RarInputProperty.of()));
    }
}
