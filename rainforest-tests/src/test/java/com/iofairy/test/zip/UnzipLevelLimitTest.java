package com.iofairy.test.zip;

import com.iofairy.falcon.zip.ArchiveFormat;
import com.iofairy.rainforest.zip.ac.SuperAC;
import com.iofairy.rainforest.zip.ac.SuperACs;
import com.iofairy.rainforest.zip.base.ZipLogLevel;
import com.iofairy.tuple.Tuple;
import com.iofairy.tuple.Tuple2;
import org.junit.jupiter.api.Test;
import org.slf4j.bridge.SLF4JBridgeHandler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * unzipLevel 的强制层级上限（{@link SuperACs#MAX_UNZIP_LEVEL}）回归测试：
 * -1（无限解压）与超过上限的正数均在门面入口被强制合规化为 {@link SuperACs#MAX_UNZIP_LEVEL}，
 * 即与显式传入 {@link SuperACs#MAX_UNZIP_LEVEL} 完全等价
 *
 * @author GG
 * @version 1.2
 * @date 2026/12/12
 */
public class UnzipLevelLimitTest {
    static {
        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();
    }

    /**
     * 构造 N 层自嵌套 zip：第 i 层包内含一个文本文件和下一层的 zip 包（模拟 zip quine 的无限自嵌套结构）
     */
    private byte[] nestedZip(int levels) throws Exception {
        byte[] zipBytes = null;
        for (int i = levels; i >= 0; i--) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (ZipOutputStream zos = new ZipOutputStream(bos)) {
                zos.putNextEntry(new ZipEntry("file-level-" + i + ".txt"));
                zos.write(("level-" + i).getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
                if (zipBytes != null) {
                    zos.putNextEntry(new ZipEntry("inner-" + (i + 1) + ".zip"));
                    zos.write(zipBytes);
                    zos.closeEntry();
                }
            }
            zipBytes = bos.toByteArray();
        }
        return zipBytes;
    }

    /**
     * -1（无限解压）应被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，不会无限递归
     */
    @Test
    void unzipLevelMinusOneIsCapped() throws Exception {
        List<Tuple2<Integer, String>> rs = new ArrayList<>();
        byte[] zipBytes = nestedZip(40);

        SuperAC.unzip(
                new ByteArrayInputStream(zipBytes),
                ArchiveFormat.ZIP,
                "quine-sim.zip",
                -1,
                null,
                null,
                null,
                null,
                (input, times, zipName, entryName) -> {
                    rs.add(Tuple.of(times, entryName));
                    return times;
                },
                ZipLogLevel.NONE,
                SuperACs.allSupportedSuperACs());

        /*
         * 层级计数：-1 在门面入口被合规化为 30（与显式传入 30 等价）
         * 最外层包（unzipLevel=30）内的文件（unzipTimes=1）
         * + 第 1~29 层嵌套包内的文件（unzipTimes=2..30）
         * + 第 30 层嵌套包（unzipLevel=0，只解压当前层）内的文件（unzipTimes=31）
         * 共打开 31 层包，每层提取 1 个文本文件
         */
        assertEquals(SuperACs.MAX_UNZIP_LEVEL + 1, rs.size());
    }

    /**
     * 超过上限的显式正数（45 层）应在门面入口被强制合规化为 {@link SuperACs#MAX_UNZIP_LEVEL}
     */
    @Test
    void explicitUnzipLevelAboveMaxIsCapped() throws Exception {
        List<Tuple2<Integer, String>> rs = new ArrayList<>();
        byte[] zipBytes = nestedZip(40);

        SuperAC.unzip(
                new ByteArrayInputStream(zipBytes),
                ArchiveFormat.ZIP,
                "quine-sim.zip",
                45,
                null,
                null,
                null,
                null,
                (input, times, zipName, entryName) -> {
                    rs.add(Tuple.of(times, entryName));
                    return times;
                },
                ZipLogLevel.NONE,
                SuperACs.allSupportedSuperACs());

        /*
         * 显式 45 层被合规化为 30 层：文件分布与 -1 场景完全相同（MAX_UNZIP_LEVEL + 1 个）
         */
        assertEquals(SuperACs.MAX_UNZIP_LEVEL + 1, rs.size());
    }

    /**
     * 超大的显式正数（100 万层，模拟调用方误传或攻击输入）同样被强制限制，
     * 对自嵌套包（quine）不会产生无界递归
     */
    @Test
    void hugeUnzipLevelIsCapped() throws Exception {
        List<Tuple2<Integer, String>> rs = new ArrayList<>();
        byte[] zipBytes = nestedZip(40);

        SuperAC.unzip(
                new ByteArrayInputStream(zipBytes),
                ArchiveFormat.ZIP,
                "quine-sim.zip",
                1_000_000,
                null,
                null,
                null,
                null,
                (input, times, zipName, entryName) -> {
                    rs.add(Tuple.of(times, entryName));
                    return times;
                },
                ZipLogLevel.NONE,
                SuperACs.allSupportedSuperACs());

        assertEquals(SuperACs.MAX_UNZIP_LEVEL + 1, rs.size());
    }

    /**
     * 合规化等价性：-1 与显式传入 {@link SuperACs#MAX_UNZIP_LEVEL} 的解压行为完全一致
     * （返回的文件清单逐项相同），证明门面合规化就是"当作显式 30 来解压"
     */
    @Test
    void cappedMinusOneEquivalentToExplicitMax() throws Exception {
        List<Tuple2<Integer, String>> rsMinusOne = new ArrayList<>();
        List<Tuple2<Integer, String>> rsExplicitMax = new ArrayList<>();
        byte[] zipBytes = nestedZip(40);

        SuperAC.unzip(
                new ByteArrayInputStream(zipBytes),
                ArchiveFormat.ZIP,
                "quine-sim.zip",
                -1,
                null,
                null,
                null,
                null,
                (input, times, zipName, entryName) -> {
                    rsMinusOne.add(Tuple.of(times, entryName));
                    return times;
                },
                ZipLogLevel.NONE,
                SuperACs.allSupportedSuperACs());

        SuperAC.unzip(
                new ByteArrayInputStream(zipBytes),
                ArchiveFormat.ZIP,
                "quine-sim.zip",
                SuperACs.MAX_UNZIP_LEVEL,
                null,
                null,
                null,
                null,
                (input, times, zipName, entryName) -> {
                    rsExplicitMax.add(Tuple.of(times, entryName));
                    return times;
                },
                ZipLogLevel.NONE,
                SuperACs.allSupportedSuperACs());

        assertEquals(rsExplicitMax, rsMinusOne);
    }

    /**
     * 小于上限的显式正数不受任何影响，按指定层级精确解压
     */
    @Test
    void explicitSmallUnzipLevelStillHonored() throws Exception {
        List<Tuple2<Integer, String>> rs = new ArrayList<>();
        byte[] zipBytes = nestedZip(40);

        SuperAC.unzip(
                new ByteArrayInputStream(zipBytes),
                ArchiveFormat.ZIP,
                "quine-sim.zip",
                5,
                null,
                null,
                null,
                null,
                (input, times, zipName, entryName) -> {
                    rs.add(Tuple.of(times, entryName));
                    return times;
                },
                ZipLogLevel.NONE,
                SuperACs.allSupportedSuperACs());

        /*
         * 显式 5 层：最外层文件 + 第 1~4 层嵌套包内的文件 + 第 5 层（unzipLevel=0 那一层）自己的文件
         */
        assertEquals(6, rs.size());
    }
}
