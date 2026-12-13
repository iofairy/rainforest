package com.iofairy.test.zip;

import com.iofairy.falcon.zip.ArchiveFormat;
import com.iofairy.rainforest.zip.ac.SuperAC;
import com.iofairy.rainforest.zip.ac.SuperACs;
import com.iofairy.rainforest.zip.ac.SuperZipProtected;
import com.iofairy.rainforest.zip.base.ZipLogLevel;
import com.iofairy.rainforest.zip.config.PasswordProvider;
import org.junit.jupiter.api.Test;
import org.slf4j.bridge.SLF4JBridgeHandler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SuperACs#allSupportedSuperACs()} 及其带密码重载的回归测试：
 * 带密码版本的 ZIP 槽位为 {@link SuperZipProtected}，且构建格式 Map 时无冲突，普通 zip 可正常解压
 *
 * @author GG
 * @version 1.0
 * @date 2026/12/13
 */
public class AllSupportedSuperACsTest {
    static {
        SLF4JBridgeHandler.removeHandlersForRootLogger();
        SLF4JBridgeHandler.install();
    }

    /**
     * 带密码重载返回的实例集合应包含 {@link SuperZipProtected}，且按格式构建 Map 后每个格式恰好一个处理器
     */
    @Test
    public void passwordVersionContainsSuperZipProtected() {
        List<SuperACs> acs = SuperACs.allSupportedSuperACs(PasswordProvider.of());
        assertEquals(SuperACs.allSupportedSuperACs().size(), acs.size());

        assertTrue(acs.stream().anyMatch(ac -> ac instanceof SuperZipProtected));
        assertTrue(acs.stream().noneMatch(ac -> "SuperZip".equals(ac.getClass().getSimpleName())));

        Map<ArchiveFormat, SuperACs> map = new HashMap<>();
        for (SuperACs ac : acs) {
            map.put(ac.format(), ac);
        }
        assertEquals(acs.size(), map.size());
    }

    /**
     * 带密码版本（密码未匹配到时）对普通无加密 zip 仍可正常解压
     */
    @Test
    public void passwordVersionUnzipsPlainZip() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bos)) {
            zos.putNextEntry(new ZipEntry("hello.txt"));
            zos.write("hello zip".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        List<String> entryNames = new java.util.ArrayList<>();
        SuperAC.unzip(
                new ByteArrayInputStream(bos.toByteArray()),
                ArchiveFormat.ZIP,
                "plain.zip",
                0,
                null,
                null,
                null,
                null,
                (input, times, zipName, entryName) -> {
                    entryNames.add(entryName);
                    return times;
                },
                ZipLogLevel.NONE,
                SuperACs.allSupportedSuperACs(PasswordProvider.of()));
        assertEquals(1, entryNames.size());
        assertEquals("hello.txt", entryNames.get(0));
    }
}
