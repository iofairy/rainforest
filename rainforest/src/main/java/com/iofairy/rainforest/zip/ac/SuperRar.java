/*
 * Copyright (C) 2021 iofairy, <https://github.com/iofairy/rainforest>
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.iofairy.rainforest.zip.ac;

import com.github.junrar.Archive;
import com.github.junrar.ArchiveOptions;
import com.github.junrar.UnrarCallback;
import com.github.junrar.rarfile.FileHeader;
import com.iofairy.falcon.io.IOs;
import com.iofairy.falcon.io.MultiByteArrayInputStream;
import com.iofairy.falcon.zip.ArchiveFormat;
import com.iofairy.lambda.*;
import com.iofairy.rainforest.zip.attr.RarInputProperty;
import com.iofairy.rainforest.zip.base.*;
import com.iofairy.rainforest.zip.config.PasswordProvider;
import com.iofairy.tcf.Close;
import com.iofairy.tuple.Tuple2;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.apache.commons.compress.PasswordRequiredException;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.*;

/**
 * 超级RAR解压缩（<b>仅支持解压，不支持重压缩</b>）<br>
 * <br>
 * 基于 <a href="https://github.com/junrar/junrar">junrar</a> 实现，junrar 为<b>可选依赖</b>（{@code <optional>true</optional>}）：
 * 未引入 junrar 依赖时，只要不使用 {@code SuperRar}，本库其余功能完全不受影响。<br>
 * <b>许可说明：</b>junrar 采用 UnRAR freeware 许可，<b>仅允许 RAR 解压用途</b>，禁止用于实现 RAR (WinRAR) 兼容的压缩器，商用解压免费无限制。<br>
 * <br>
 * <b>其他说明：</b>
 * <ul>
 * <li><b>不支持重压缩：</b>RAR 的压缩算法是闭源的（UnRAR 许可明确禁止用它实现 RAR 压缩器），因此 {@link #reZip(InputStream, String, String, int, int, PT2, PT3, PT3, PT3, PT3, PT3, RT2, RT2, RT4, RT4, RT4, RT5, ZipLogLevel, Map, String)} 抛出 {@link UnsupportedOperationException}。
 * 若 reZip 场景可能包含嵌套的 RAR 条目，请<b>勿</b>将 {@code SuperRar} 放入 {@code superACs} 列表（此时 RAR 条目会作为普通文件原样保留在输出包中）</li>
 * <li><b>内存占用：</b>junrar 的 {@link Archive} 需要 seek 支持，且依赖 {@code InputStream.available()} 判断卷长度（部分顺序流如 zip4j 的 {@code ZipInputStream} 恒返回 1，会静默解析出 0 个头），因此输入流会先完整读入内存再交给 junrar；解压时每个条目也会先完整读入内存再处理（junrar 解压线程与条目流的同步要求）。<b>所以 {@code unzipFast} 对 RAR 而言内存开销与 {@code unzip} 基本相同</b>，这是 junrar 随机访问设计所限</li>
 * <li><b>不支持分卷 RAR</b>（.part1.rar、.r00 等多分卷），流式输入无法定位其余分卷</li>
 * <li><b>文件名解码：</b>由 junrar 内置解码（unrar 语义），不可配置字符集</li>
 * <li><b>解压进度回调：</b>可通过 {@link RarInputProperty} 的 {@code setUnrarCallback(...)}（链式 setter）设置 junrar 的 {@link UnrarCallback}，
 * 解压过程中会上报进度（{@code volumeProgressChanged}，参数为压缩后字节数）；不设置则无回调</li>
 * </ul>
 *
 * @since 0.7.2
 */
@Getter
@ToString
@NoArgsConstructor
public class SuperRar extends SuperACs {
    private RarInputProperty unzipInputProperty = RarInputProperty.of();
    private RarInputProperty reZipInputProperty = RarInputProperty.of();
    private PasswordProvider unzipPasswordProvider = PasswordProvider.of();

    public SuperRar(RarInputProperty unzipInputProperty, RarInputProperty reZipInputProperty, PasswordProvider unzipPasswordProvider) {
        this.unzipInputProperty = unzipInputProperty == null ? RarInputProperty.of() : unzipInputProperty;
        this.reZipInputProperty = reZipInputProperty == null ? RarInputProperty.of() : reZipInputProperty;
        this.unzipPasswordProvider = unzipPasswordProvider == null ? PasswordProvider.of() : unzipPasswordProvider;
    }

    public static SuperRar of() {
        return new SuperRar();
    }

    public static SuperRar of(RarInputProperty unzipInputProperty, RarInputProperty reZipInputProperty, PasswordProvider unzipPasswordProvider) {
        return new SuperRar(unzipInputProperty, reZipInputProperty, unzipPasswordProvider);
    }

    public SuperRar setUnzipInputProperty(RarInputProperty unzipInputProperty) {
        this.unzipInputProperty = unzipInputProperty == null ? RarInputProperty.of() : unzipInputProperty;
        return this;
    }

    public SuperRar setReZipInputProperty(RarInputProperty reZipInputProperty) {
        this.reZipInputProperty = reZipInputProperty == null ? RarInputProperty.of() : reZipInputProperty;
        return this;
    }

    public SuperRar setUnzipPasswordProvider(PasswordProvider unzipPasswordProvider) {
        this.unzipPasswordProvider = unzipPasswordProvider == null ? PasswordProvider.of() : unzipPasswordProvider;
        return this;
    }

    @Override
    public ArchiveFormat format() {
        return ArchiveFormat.RAR;
    }

    /**
     * 压缩包解压并处理文件（自动解压）<br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * <li><b>此方法仅供库内部递归调用，外部调用者请使用静态方法： {@link SuperAC#unzip(InputStream, ArchiveFormat, String, int, PT3, PT3, PT3, RT4, RT4, ZipLogLevel, List)}</b>
     * </ul>
     *
     * @param is                输入流
     * @param parentZipName     父级压缩包文件名
     * @param zipFileName       压缩包文件名
     * @param unzipTimes        压缩包的第几层。最开始的压缩包解压后，里面的文件为第一层，压缩包里的压缩包再解压，则加一层。以此类推……
     * @param unzipLevel        解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link SuperACs#MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param unzipFilter       内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter       除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipFilter 压缩包解压缩前的Action前的过滤器，为{@code null}则<b>都不处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipAction 解压之前的操作 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param otherAction       非压缩包的处理逻辑 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param zipLogLevel       解压缩日志等级
     * @param superACs          支持哪些类型的压缩/解压处理器（理论上应该传入不可变的Map{@link Collections#unmodifiableMap(Map)}，避免被外部修改）
     * @param unzipId           解压ID，用于日志记录
     * @return 返回任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception 处理过程可能抛异常
     */
    @Override
    protected <R> List<R> unzip(final InputStream is,
                                String parentZipName,
                                String zipFileName,
                                final int unzipTimes,
                                final int unzipLevel,
                                PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                PT3<? super Integer, ? super String, ? super String, Exception> beforeUnzipFilter,
                                RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> beforeUnzipAction,
                                RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> otherAction,
                                ZipLogLevel zipLogLevel,
                                Map<ArchiveFormat, SuperACs> superACs,
                                String unzipId
    ) throws Exception {

        if (zipFileName == null) zipFileName = "";

        // >>> 打印日志参数
        unzipId = getUnzipId(5, unzipId);
        final String logSource = getClass().getSimpleName() + ".unzip()";
        // <<< 打印日志参数

        // 按文件名获取密码
        char[] password = unzipPasswordProvider.getPassword(zipFileName);

        final ArrayList<R> rs = new ArrayList<>();
        Archive archive = null;
        MultiByteArrayInputStream archiveIs = null;
        try {
            Map<ArchiveFormat, SuperACs> unzipACMap = toSuperACMap(superACs);

            /*
             junrar 依赖 InputStream.available() 判断卷长度（InputStreamVolume.getLength()），
             而部分顺序流的 available() 语义并非"剩余字节数"（如 zip4j 的 ZipInputStream 恒返回 1），
             会导致 junrar 静默解析出 0 个头。因此统一先将输入流完整读入内存再交给 junrar
             （MultiByteArrayInputStream 的 available() 为真实剩余字节数）
             */
            archiveIs = is instanceof MultiByteArrayInputStream ? (MultiByteArrayInputStream) is : IOs.toMultiBAIS(is);
            archive = getArchive(archiveIs, unzipInputProperty, password);

            if (password == null && archive.isPasswordProtected()) {
                throw new PasswordRequiredException(zipFileName);
            }

            final int newUnzipTimes = unzipTimes + 1;
            final int newUnzipLevel = unzipLevel <= 0 ? unzipLevel : unzipLevel - 1;

            FileHeader header;
            while ((header = archive.nextFileHeader()) != null) {
                if (header.isDirectory()) continue;

                String entryFileName = header.getFileName();
                if (hasPathTraversalRisk(entryFileName)) {
                    LogPrinter.printSkipEntryLogs(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);
                    continue;
                }

                /*
                 junrar 的 getInputStream 会立即启动后台线程解压：若流未被完整读取就关闭（如条目被过滤器拒绝、未注册 otherAction），
                 该条目的解压线程会与下一个条目的解压线程并发访问同一非线程安全的 channel，导致数据错乱（CRC 失败 / Pipe closed）。
                 因此必须先将条目完整读入内存（读到 EOF 会与解压线程同步），再进行后续处理
                 */
                InputStream pipeIs = archive.getInputStream(header);
                try (MultiByteArrayInputStream entryIs = IOs.toMultiBAIS(pipeIs)) {
                    unzip(entryIs, rs, zipFileName, entryFileName, unzipTimes, unzipLevel, newUnzipTimes, newUnzipLevel, unzipACMap,
                            unzipFilter, otherFilter, beforeUnzipFilter, beforeUnzipAction, otherAction, zipLogLevel, unzipId, logSource);
                } finally {
                    Close.close(pipeIs);
                }

            }
        } finally {
            Close.close(archive);
            Close.close(archiveIs);
            Close.close(is);
        }
        return rs;
    }


    /**
     * 压缩包解压并处理文件<b>（快速自动解压，更节约内存）</b><br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * <li><b>此方法仅供库内部递归调用，外部调用者请使用静态方法： {@link SuperAC#unzipFast(InputStream, ArchiveFormat, String, int, PT3, PT3, RT5, ZipLogLevel, List)}</b>
     * </ul>
     *
     * @param is            输入流
     * @param parentZipName 父级压缩包文件名
     * @param zipFileName   压缩包文件名
     * @param unzipTimes    压缩包的第几层。最开始的压缩包解压后，里面的文件为第一层，压缩包里的压缩包再解压，则加一层。以此类推……
     * @param unzipLevel    解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link SuperACs#MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param unzipFilter   内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter   除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherAction   非压缩包的处理逻辑 {@code RT5<InputStream, Integer, String, String, Set<AutoCloseable>, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 外部调用者需要程序自动关闭的资源集合, 返回值)}<br>
     *                      <u><b>外部调用者需要程序自动关闭的资源集合：</b>外部调用者有自己需要关闭的资源，这些资源通常引用了内部的InputStream，为了避免将内部的InputStream关闭，则需要将InputStream复制一份，再关闭。但这会极大影响性能。
     *                      为了提高性能，外部调用者可以不必自己关闭资源，将需要关闭的资源添加进{@code Set<AutoCloseable>}，交由程序内部来进行关闭。</u>
     * @param zipLogLevel   解压缩日志等级
     * @param superACs      支持哪些类型的压缩/解压处理器（理论上应该传入不可变的Map{@link Collections#unmodifiableMap(Map)}，避免被外部修改）
     * @param closeables    解压过程涉及到的所有需要关闭的资源
     * @param unzipId       解压ID，用于日志记录
     * @param <R>           Action返回值类型
     * @return 返回任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception 处理过程可能抛异常
     * @since 0.3.2
     */
    @Override
    protected <R> List<R> unzipFast(InputStream is,
                                    String parentZipName,
                                    String zipFileName,
                                    int unzipTimes,
                                    int unzipLevel,
                                    PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                    PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                    RT5<InputStream, ? super Integer, ? super String, ? super String, ? super Set<AutoCloseable>, ? extends R, Exception> otherAction,
                                    ZipLogLevel zipLogLevel,
                                    Map<ArchiveFormat, SuperACs> superACs,
                                    Set<AutoCloseable> closeables,
                                    String unzipId
    ) throws Exception {

        if (zipFileName == null) zipFileName = "";

        // >>> 打印日志参数
        unzipId = getUnzipId(5, unzipId);
        final String logSource = getClass().getSimpleName() + ".unzipFast()";
        // <<< 打印日志参数

        // 按文件名获取密码
        char[] password = unzipPasswordProvider.getPassword(zipFileName);

        final ArrayList<R> rs = new ArrayList<>();
        Archive archive = null;
        MultiByteArrayInputStream archiveIs = null;
        try {
            Map<ArchiveFormat, SuperACs> unzipACMap = toSuperACMap(superACs);

            /*
             同 unzip()：junrar 依赖 available() 判断卷长度，顺序流（如 zip4j ZipInputStream）语义不符
             会导致静默解析出 0 个头，先将输入流完整读入内存再交给 junrar
             */
            archiveIs = is instanceof MultiByteArrayInputStream ? (MultiByteArrayInputStream) is : IOs.toMultiBAIS(is);
            archive = getArchive(archiveIs, unzipInputProperty, password);

            if (password == null && archive.isPasswordProtected()) {
                throw new PasswordRequiredException(zipFileName);
            }

            final int newUnzipTimes = unzipTimes + 1;
            final int newUnzipLevel = unzipLevel <= 0 ? unzipLevel : unzipLevel - 1;

            FileHeader header;
            while ((header = archive.nextFileHeader()) != null) {
                if (header.isDirectory()) continue;

                String entryFileName = header.getFileName();
                if (hasPathTraversalRisk(entryFileName)) {
                    LogPrinter.printSkipEntryLogs(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);
                    continue;
                }

                /*
                 同 unzip()：junrar 解压线程必须等条目流被完整读取后才会结束，先读入内存再处理，避免并发访问 channel。
                 复制出的内存流交由 closeables 统一关闭（otherAction 可能延迟消费）
                 */
                InputStream pipeIs = archive.getInputStream(header);
                MultiByteArrayInputStream entryIs;
                try {
                    entryIs = IOs.toMultiBAIS(pipeIs);
                } finally {
                    Close.close(pipeIs);
                }
                closeables.add(entryIs);

                unzipFast(entryIs, rs, zipFileName, entryFileName, unzipTimes, unzipLevel, newUnzipTimes, newUnzipLevel, unzipACMap,
                        unzipFilter, otherFilter, otherAction, zipLogLevel, unzipId, logSource, closeables);

            }
        } finally {
            Close.close(archive);
            Close.close(archiveIs);
            closeables.add(is);
        }
        return rs;
    }

    /**
     * 解压处理压缩包中的文件并重新打包压缩（自动解压缩）<br>
     * <br>
     * <b>注：</b>RAR 的压缩算法是闭源的（UnRAR 许可明确禁止用它实现 RAR 压缩器），因此 <b>RAR 不支持重压缩</b>，本方法固定抛出 {@link UnsupportedOperationException}。<br>
     * 若 reZip 场景可能包含嵌套的 RAR 条目，请<b>勿</b>将 {@code SuperRar} 放入 {@code superACs} 列表（此时 RAR 条目会作为普通文件原样保留在输出包中）
     *
     * @param is 输入流
     * @return 无返回值，固定抛出 {@link UnsupportedOperationException}
     * @throws UnsupportedOperationException RAR 不支持重压缩
     */
    @Override
    protected <R> ZipResult<R> reZip(final InputStream is,
                                     String parentZipName,
                                     String zipFileName,
                                     final int unzipTimes,
                                     final int unzipLevel,
                                     PT2<? super Integer, ? super String, Exception> addFileFilter,
                                     PT3<? super Integer, ? super String, ? super String, Exception> deleteFileFilter,
                                     PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                     PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                     PT3<? super Integer, ? super String, ? super String, Exception> beforeUnzipFilter,
                                     PT3<? super Integer, ? super String, ? super String, Exception> afterZipFilter,
                                     RT2<? super Integer, ? super String, Tuple2<List<AddFile>, List<R>>, Exception> addFilesAction,
                                     RT2<? super Integer, ? super String, Tuple2<List<AddBytes>, List<R>>, Exception> addBytesAction,
                                     RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> deleteFileAction,
                                     RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> beforeUnzipAction,
                                     RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> afterZipAction,
                                     RT5<InputStream, OutputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> otherAction,
                                     ZipLogLevel zipLogLevel,
                                     Map<ArchiveFormat, SuperACs> superACs,
                                     String unzipId
    ) throws Exception {
        throw new UnsupportedOperationException("RAR 格式的压缩算法是闭源的（UnRAR 许可仅允许解压），无法重新打包为 RAR。" +
                "若 reZip 场景包含嵌套的 RAR 条目，请勿将 SuperRar 放入 superACs 列表（RAR 条目会作为普通文件原样保留在输出包中）。" +
                "解压ID：[" + getUnzipId(5, unzipId) + "]，压缩包【" + zipFileName + "】");
    }

    /**
     * 构造 junrar 的 {@link Archive}（密码、字典大小上限与解压回调按配置传入）
     *
     * @param is            输入流（调用方保证其 {@code available()} 语义正确）
     * @param inputProperty RAR 解压配置（字典大小上限、解压回调）
     * @param password      解压密码，{@code null} 表示无密码
     * @return junrar 的 {@link Archive} 实例
     * @throws Exception 构造 {@link Archive} 过程可能抛出的异常
     */
    private static Archive getArchive(InputStream is, RarInputProperty inputProperty, char[] password) throws Exception {
        ArchiveOptions.Builder builder = ArchiveOptions.builder();
        if (password != null) builder.password(password);
        if (inputProperty.getMaxDictionarySize() != null) builder.maxDictionarySize(inputProperty.getMaxDictionarySize());
        if (inputProperty.getUnrarCallback() != null) builder.unrarCallback(inputProperty.getUnrarCallback());
        return new Archive(is, builder.build());
    }

}
