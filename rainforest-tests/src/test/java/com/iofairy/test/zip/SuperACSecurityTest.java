package com.iofairy.test.zip;

import cn.hutool.core.io.IoUtil;
import com.iofairy.falcon.zip.ArchiveFormat;
import com.iofairy.rainforest.zip.ac.SuperAC;
import com.iofairy.rainforest.zip.ac.SuperACs;
import com.iofairy.rainforest.zip.base.ZipLogLevel;
import com.iofairy.rainforest.zip.base.ZipResult;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SuperAC 安全相关测试：路径遍历检查、tar 链接条目处理
 */
public class SuperACSecurityTest {

    /**
     * hasPathTraversalRisk 全形态覆盖：绝对路径、各种 .. 形态、易混淆的安全形态
     */
    @Test
    public void pathTraversalRiskForms() {
        /* 有风险：相对路径遍历的各种形态 */
        assertTrue(SuperACs.hasPathTraversalRisk("../x.txt"));
        assertTrue(SuperACs.hasPathTraversalRisk("..\\x.txt"));
        assertTrue(SuperACs.hasPathTraversalRisk(".."));
        assertTrue(SuperACs.hasPathTraversalRisk("a/.."));
        assertTrue(SuperACs.hasPathTraversalRisk("a\\.."));
        assertTrue(SuperACs.hasPathTraversalRisk("a/../b.txt"));
        assertTrue(SuperACs.hasPathTraversalRisk("a/../.."));
        assertTrue(SuperACs.hasPathTraversalRisk("a\\../b"));

        /* 有风险：绝对路径 */
        assertTrue(SuperACs.hasPathTraversalRisk("/etc/passwd"));
        assertTrue(SuperACs.hasPathTraversalRisk("\\Windows\\evil"));
        assertTrue(SuperACs.hasPathTraversalRisk("C:\\evil.txt"));
        assertTrue(SuperACs.hasPathTraversalRisk("d:evil"));

        /* 安全：易混淆形态 */
        assertFalse(SuperACs.hasPathTraversalRisk("normal.txt"));
        assertFalse(SuperACs.hasPathTraversalRisk("a/b/c.txt"));
        assertFalse(SuperACs.hasPathTraversalRisk("a..b/c..d.txt"));
        assertFalse(SuperACs.hasPathTraversalRisk("..hidden"));
        assertFalse(SuperACs.hasPathTraversalRisk("..."));
        assertFalse(SuperACs.hasPathTraversalRisk("a/.../b"));
        assertFalse(SuperACs.hasPathTraversalRisk(""));
        assertFalse(SuperACs.hasPathTraversalRisk(null));
    }

    /**
     * reZip 时，各种路径遍历形态的条目均被跳过，不写入输出包
     */
    @Test
    public void reZipSkipsPathTraversalEntries() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            String[] riskNames = {"../evil.txt", "a/..", "..", "..\\evil.txt", "/abs.txt", "\\abs.txt", "C:\\evil.txt", "a/../b/../../c.txt"};
            for (String name : riskNames) {
                zos.putNextEntry(new ZipEntry(name));
                zos.closeEntry();
            }
            zos.putNextEntry(new ZipEntry("normal.txt"));
            zos.write("hello".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        List<String> processed = new ArrayList<>();
        SuperAC.reZip(new ByteArrayInputStream(bos.toByteArray()), ArchiveFormat.ZIP, "traversal.zip", 0,
                null, null, null, null, null, null, null, null, null, null, null,
                (is, os, times, zipName, entryName) -> {
                    processed.add(entryName);
                    IoUtil.copy(is, os);
                    return null;
                },
                ZipLogLevel.NONE, SuperACs.allSupportedSuperACs());

        assertEquals(Collections.singletonList("normal.txt"), processed);
    }

    /**
     * reZip 含符号链接的 tar：链接条目保留链接语义原样写出（不再降级为 0 字节普通文件），普通文件正常处理
     */
    @Test
    public void reZipPreservesTarSymlink() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tos = new TarArchiveOutputStream(bos)) {
            byte[] data = "hello tar".getBytes(StandardCharsets.UTF_8);
            TarArchiveEntry fileEntry = new TarArchiveEntry("target.txt");
            fileEntry.setSize(data.length);
            tos.putArchiveEntry(fileEntry);
            tos.write(data);
            tos.closeArchiveEntry();

            TarArchiveEntry linkEntry = new TarArchiveEntry("link.txt", TarConstants.LF_SYMLINK);
            linkEntry.setLinkName("target.txt");
            tos.putArchiveEntry(linkEntry);
            tos.closeArchiveEntry();
        }

        List<String> processed = new ArrayList<>();
        ZipResult<String> zipResult = SuperAC.reZip(new ByteArrayInputStream(bos.toByteArray()), ArchiveFormat.TAR, "links.tar", 0,
                null, null, null, null, null, null, null, null, null, null, null,
                (is, os, times, zipName, entryName) -> {
                    processed.add(entryName);
                    IoUtil.copy(is, os);
                    return null;
                },
                ZipLogLevel.NONE, SuperACs.allSupportedSuperACs());

        /* 链接条目无文件内容，不再走普通文件处理 */
        assertEquals(Collections.singletonList("target.txt"), processed);

        /* 输出包中：普通文件保持普通文件，链接条目保留符号链接语义与链接目标 */
        try (TarArchiveInputStream tis = new TarArchiveInputStream(new ByteArrayInputStream(concat(zipResult.getBytes())))) {
            TarArchiveEntry e1 = tis.getNextTarEntry();
            assertEquals("target.txt", e1.getName());
            assertTrue(e1.isFile());

            TarArchiveEntry e2 = tis.getNextTarEntry();
            assertEquals("link.txt", e2.getName());
            assertTrue(e2.isSymbolicLink());
            assertEquals("target.txt", e2.getLinkName());

            assertNull(tis.getNextTarEntry());
        }
    }

    private static byte[] concat(byte[][] arrays) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        for (byte[] array : arrays) {
            bos.write(array, 0, array.length);
        }
        return bos.toByteArray();
    }
}
