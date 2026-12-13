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

import com.github.luben.zstd.ZstdInputStream;
import com.github.luben.zstd.ZstdOutputStream;
import com.iofairy.falcon.fs.FileName;
import com.iofairy.falcon.fs.FilePath;
import com.iofairy.falcon.fs.PathInfo;
import com.iofairy.falcon.io.IOs;
import com.iofairy.falcon.io.MultiByteArrayInputStream;
import com.iofairy.falcon.io.MultiByteArrayOutputStream;
import com.iofairy.time.Stopwatch;
import com.iofairy.falcon.zip.ArchiveFormat;
import com.iofairy.lambda.*;
import com.iofairy.rainforest.zip.attr.GzipInputProperty;
import com.iofairy.rainforest.zip.attr.GzipOutputProperty;
import com.iofairy.rainforest.zip.attr.SevenZipInputProperty;
import com.iofairy.rainforest.zip.attr.ZstdInputProperty;
import com.iofairy.rainforest.zip.attr.ZstdOutputProperty;
import com.iofairy.rainforest.zip.config.PasswordProvider;
import com.iofairy.rainforest.zip.base.*;
import com.iofairy.rainforest.zip.utils.ZipKit;
import com.iofairy.top.G;
import com.iofairy.top.O;
import com.iofairy.top.S;
import com.iofairy.tuple.Tuple;
import com.iofairy.tuple.Tuple2;
import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.ZipModel;
import net.lingala.zip4j.model.ZipParameters;
import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveOutputStream;
import org.apache.commons.compress.archivers.sevenz.SevenZFile;
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipParameters;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.Charset;
import java.util.*;

import static com.iofairy.falcon.zip.ArchiveFormat.*;
import static com.iofairy.validator.Preconditions.*;

/**
 * 接口 {@link SuperAC} 的抽象实现类，用于放置公共方法
 *
 * @since 0.2.0
 */
public abstract class SuperACs implements SuperAC {
    private static final char[] LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray();
    private static final char[] NUMBERS = "0123456789".toCharArray();
    public static final int INIT_UNZIP_TIMES = 1;       // 初始的解压次数
    /**
     * unzipLevel 传 -1（无限解压）时，内部强制的最大解压层级<br>
     * 自嵌套压缩包（zip quine，解压产物中包含其自身）在无限解压模式下会导致无限递归，最终 OOM 或死循环，因此必须设置绝对层级上限
     */
    public static final int MAX_UNZIP_LEVEL = 30;

    /**
     * 压缩包解压并处理文件（自动解压）<br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     * 解压请使用静态方法： {@link SuperAC#unzip(InputStream, ArchiveFormat, String, int, PT3, PT3, PT3, RT4, RT4, ZipLogLevel, List)}
     *
     * @param is                输入流
     * @param parentZipName     父级压缩包文件名
     * @param zipFileName       压缩包文件名
     * @param unzipTimes        压缩包的第几层。最开始的压缩包解压后，里面的文件为第一层，压缩包里的压缩包再解压，则加一层。以此类推……
     * @param unzipLevel        解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link #MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link #MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param unzipFilter       内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter       除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipFilter 压缩包解压缩前的Action前的过滤器，为{@code null}则<b>都不处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipAction 解压之前的操作 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param otherAction       非压缩包的处理逻辑 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param zipLogLevel       解压缩日志等级
     * @param superACs          支持哪些类型的压缩/解压处理器（理论上应该传入不可变的Map{@link Collections#unmodifiableMap(Map)}，避免被外部修改）
     * @param unzipId           解压ID，用于日志记录
     * @param <R>               Action返回值类型
     * @return 返回任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception 处理过程可能抛异常
     */
    protected abstract <R> List<R> unzip(InputStream is,
                                         String parentZipName,
                                         String zipFileName,
                                         int unzipTimes,
                                         int unzipLevel,
                                         PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                         PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                         PT3<? super Integer, ? super String, ? super String, Exception> beforeUnzipFilter,
                                         RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> beforeUnzipAction,
                                         RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> otherAction,
                                         ZipLogLevel zipLogLevel,
                                         Map<ArchiveFormat, SuperACs> superACs,
                                         String unzipId
    ) throws Exception;

    /**
     * 压缩包解压并处理文件<b>（快速自动解压，更节约内存）</b><br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     * 解压请使用静态方法： {@link SuperAC#unzipFast(InputStream, ArchiveFormat, String, int, PT3, PT3, RT5, ZipLogLevel, List)}
     *
     * @param is            输入流
     * @param parentZipName 父级压缩包文件名
     * @param zipFileName   压缩包文件名
     * @param unzipTimes    压缩包的第几层。最开始的压缩包解压后，里面的文件为第一层，压缩包里的压缩包再解压，则加一层。以此类推……
     * @param unzipLevel    解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link #MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link #MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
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
    protected abstract <R> List<R> unzipFast(InputStream is,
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
    ) throws Exception;

    /**
     * 解压处理压缩包中的文件并重新打包压缩（自动解压缩）<br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     * 重压缩请使用静态方法： {@link SuperAC#reZip(InputStream, ArchiveFormat, String, int, PT2, PT3, PT3, PT3, PT3, PT3, RT2, RT2, RT4, RT4, RT4, RT5, ZipLogLevel, List)}
     *
     * @param is                输入流
     * @param parentZipName     父级压缩包文件名
     * @param zipFileName       压缩包文件名
     * @param unzipTimes        压缩包的第几层。最开始的压缩包解压后，里面的文件为第一层，压缩包里的压缩包再解压，则加一层。以此类推……
     * @param unzipLevel        解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link #MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link #MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param addFileFilter     是否添加文件，为{@code null}则<b>不添加文件</b>， {@code PT2<Integer, String, Exception>(压缩包的第几层, 父压缩包的文件名)}
     * @param deleteFileFilter  是否删除该文件，为{@code null}则<b>都不删除</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param unzipFilter       内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter       除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipFilter 压缩包解压缩前的Action的过滤器，为{@code null}则<b>都不处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param afterZipFilter    压缩包重压缩后的Action的过滤器，为{@code null}则<b>都不处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param addFilesAction    添加指定的文件到压缩包 {@code RT2<Integer, String, Tuple2<List<AddFile>, List<R>>, Exception>(压缩包的第几层, 父压缩包的文件名，返回文件列表与返回值列表)}
     * @param addBytesAction    添加指定的字节数组到压缩包 {@code RT2<Integer, String, Tuple2<List<AddBytes>, List<R>>, Exception>(压缩包的第几层, 父压缩包的文件名，返回字节数组与返回值列表)}
     * @param deleteFileAction  对删除的文件的操作（如：备份到其他地方） {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param beforeUnzipAction 解压之前的操作 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param afterZipAction    压缩之后的操作 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param otherAction       非压缩包的处理逻辑 {@code RT5<InputStream, OutputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception>(压缩之后文件流, 处理完文件的输出流，压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}<b>（处理完后，一定要写入所提供的输出流中 OutputStream）</b>
     * @param zipLogLevel       解压缩日志等级
     * @param superACs          支持哪些类型的压缩/解压处理器（理论上应该传入不可变的Map{@link Collections#unmodifiableMap(Map)}，避免被外部修改）
     * @param unzipId           解压ID，用于日志记录
     * @param <R>               Action返回值类型
     * @return 返回 压缩后的字节流数组 以及 任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception 处理过程可能抛异常
     */
    protected abstract <R> ZipResult<R> reZip(InputStream is,
                                              String parentZipName,
                                              String zipFileName,
                                              int unzipTimes,
                                              int unzipLevel,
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
    ) throws Exception;

    protected static <R> void unzip(InputStream currentIs,
                                    ArrayList<R> rs,
                                    String zipFileName,
                                    String entryFileName,
                                    int unzipTimes,
                                    int unzipLevel,
                                    int newUnzipTimes,
                                    int newUnzipLevel,
                                    Map<ArchiveFormat, SuperACs> unzipACMap,
                                    PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                    PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                    PT3<? super Integer, ? super String, ? super String, Exception> beforeUnzipFilter,
                                    RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> beforeUnzipAction,
                                    RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> otherAction,
                                    ZipLogLevel zipLogLevel,
                                    String unzipId,
                                    String logSource
    ) throws Exception {
        SuperACs superAC = getSuperAC(entryFileName, unzipACMap);

        if (superAC != null) {
            /*
             * 为了避免 currentIs 在后续的 superAC.unzip 中被关闭，这里先复制一个
             */
            try (MultiByteArrayInputStream entryIs = IOs.toMultiBAIS(currentIs)) {
                if (beforeUnzipFilter != null && beforeUnzipFilter.$(unzipTimes, zipFileName, entryFileName) && beforeUnzipAction != null) {
                    // 打印日志信息
                    LogPrinter.printBeforeAfter(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, "前");

                    R r = beforeUnzipAction.$(entryIs, unzipTimes, zipFileName, entryFileName);
                    rs.add(r);
                    entryIs.reset();      // 重复利用 MultiByteArrayInputStream，后续还要使用
                }

                if (unzipLevel != 0) {
                    if (unzipFilter == null || unzipFilter.$(unzipTimes, zipFileName, entryFileName)) {
                        // 打印日志信息
                        Stopwatch stopwatch = Stopwatch.run();
                        LogPrinter.printBeforeUnzip(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);
                        /*
                         * 解压文件
                         */
                        List<R> tmpTs = superAC.unzip(entryIs, zipFileName, entryFileName, newUnzipTimes, limitUnzipLevel(newUnzipLevel, unzipId, unzipTimes, zipFileName, zipLogLevel, logSource),
                                unzipFilter, otherFilter, beforeUnzipFilter, beforeUnzipAction, otherAction, zipLogLevel, unzipACMap, null);
                        rs.addAll(tmpTs);

                        // 打印日志信息
                        LogPrinter.printAfterUnzip(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, stopwatch);

                    }
                }
            }
        } else {
            if ((otherFilter == null || otherFilter.$(unzipTimes, zipFileName, entryFileName)) && otherAction != null) {
                // 打印日志信息
                Stopwatch stopwatch = Stopwatch.run();
                LogPrinter.printBeforeOther(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);
                /*
                 * 文件处理
                 */
                rs.add(otherAction.$(currentIs, unzipTimes, zipFileName, entryFileName));
                // 打印日志信息
                LogPrinter.printAfterOther(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, stopwatch);

            }
        }

    }


    protected static <R> void unzipFast(InputStream currentIs,
                                        ArrayList<R> rs,
                                        String zipFileName,
                                        String entryFileName,
                                        int unzipTimes,
                                        int unzipLevel,
                                        int newUnzipTimes,
                                        int newUnzipLevel,
                                        Map<ArchiveFormat, SuperACs> unzipACMap,
                                        PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                        PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                        RT5<InputStream, ? super Integer, ? super String, ? super String, ? super Set<AutoCloseable>, ? extends R, Exception> otherAction,
                                        ZipLogLevel zipLogLevel,
                                        String unzipId,
                                        String logSource,
                                        Set<AutoCloseable> closeables
    ) throws Exception {
        SuperACs superAC = getSuperAC(entryFileName, unzipACMap);

        if (superAC != null) {
            if (unzipLevel != 0) {
                if (unzipFilter == null || unzipFilter.$(unzipTimes, zipFileName, entryFileName)) {
                    // 打印日志信息
                    Stopwatch stopwatch = Stopwatch.run();
                    LogPrinter.printBeforeUnzip(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);
                    /*
                     * 解压文件
                     */
                    List<R> tmpTs = superAC.unzipFast(currentIs, zipFileName, entryFileName, newUnzipTimes, limitUnzipLevel(newUnzipLevel, unzipId, unzipTimes, zipFileName, zipLogLevel, logSource),
                            unzipFilter, otherFilter, otherAction, zipLogLevel, unzipACMap, closeables, null);
                    rs.addAll(tmpTs);

                    // 打印日志信息
                    LogPrinter.printAfterUnzip(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, stopwatch);

                }
            }
        } else {
            if ((otherFilter == null || otherFilter.$(unzipTimes, zipFileName, entryFileName)) && otherAction != null) {
                // 打印日志信息
                Stopwatch stopwatch = Stopwatch.run();
                LogPrinter.printBeforeOther(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);

                Set<AutoCloseable> tmpCloseables = new LinkedHashSet<>();
                try {
                    /*
                     * 文件处理
                     */
                    rs.add(otherAction.$(currentIs, unzipTimes, zipFileName, entryFileName, tmpCloseables));
                    // 打印日志信息
                    LogPrinter.printAfterOther(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, stopwatch);
                } finally {
                    closeables.addAll(tmpCloseables);
                }
            }
        }

    }


    protected static <R> byte[][] reZip(InputStream currentIs,
                                        ArrayList<R> rs,
                                        String zipFileName,
                                        String entryFileName,
                                        int unzipTimes,
                                        int unzipLevel,
                                        int newUnzipTimes,
                                        int newUnzipLevel,
                                        Map<ArchiveFormat, SuperACs> reZipACMap,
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
                                        String unzipId,
                                        String logSource
    ) throws Exception {
        SuperACs superAC = getSuperAC(entryFileName, reZipACMap);

        try (MultiByteArrayOutputStream entryOs = new MultiByteArrayOutputStream()) {
            byte[][] byteArrays;

            if (superAC != null) {
                /*
                 * 为了避免 currentIs 在后续的 superAC.reZip 中被关闭，这里先复制一个
                 */
                try (MultiByteArrayInputStream entryIs = IOs.toMultiBAIS(currentIs)) {
                    boolean isRunBeforeUnzipAction = beforeUnzipFilter != null && beforeUnzipFilter.$(unzipTimes, zipFileName, entryFileName) && beforeUnzipAction != null;

                    if (isRunBeforeUnzipAction) {
                        // 打印日志信息
                        LogPrinter.printBeforeAfter(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, "前");

                        R r = beforeUnzipAction.$(entryIs, unzipTimes, zipFileName, entryFileName);
                        rs.add(r);
                        entryIs.reset();      // 重复利用 MultiByteArrayInputStream，后续还要使用
                    }

                    if (unzipLevel != 0 && (unzipFilter == null || unzipFilter.$(unzipTimes, zipFileName, entryFileName))) {
                        // 打印日志信息
                        Stopwatch stopwatch = Stopwatch.run();
                        LogPrinter.printBeforeUnzip(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);
                        /*
                         * 解压并重压缩文件
                         */
                        ZipResult<R> zipResult = superAC.reZip(entryIs, zipFileName, entryFileName, newUnzipTimes, limitUnzipLevel(newUnzipLevel, unzipId, unzipTimes, zipFileName, zipLogLevel, logSource), addFileFilter,
                                deleteFileFilter, unzipFilter, otherFilter, beforeUnzipFilter, afterZipFilter, addFilesAction, addBytesAction,
                                deleteFileAction, beforeUnzipAction, afterZipAction, otherAction, zipLogLevel, reZipACMap, null);
                        rs.addAll(zipResult.getResults());
                        byteArrays = zipResult.getBytes();

                        // 打印日志信息
                        LogPrinter.printAfterUnzip(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, stopwatch);

                    } else {
                        // 打印日志信息
                        LogPrinter.printFilterLogs(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);

                        IOs.copy(entryIs, entryOs);
                        byteArrays = entryOs.toByteArrays();
                    }

                    // 这段代码需要放在此处，即使压缩包没有被修改。因为可能 isRunBeforeUnzipAction 为false，有些操作就放在 此处执行
                    if (afterZipFilter != null && afterZipFilter.$(unzipTimes, zipFileName, entryFileName) && afterZipAction != null) {
                        // 打印日志信息
                        LogPrinter.printBeforeAfter(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, "后");

                        try (MultiByteArrayInputStream afterZipIs = new MultiByteArrayInputStream(byteArrays)) {
                            R r = afterZipAction.$(afterZipIs, unzipTimes, zipFileName, entryFileName);
                            rs.add(r);
                        }
                    }
                }
            } else {
                if ((otherFilter == null || otherFilter.$(unzipTimes, zipFileName, entryFileName)) && otherAction != null) {
                    // 打印日志信息
                    Stopwatch stopwatch = Stopwatch.run();
                    LogPrinter.printBeforeOther(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);

                    /*
                     * 文件处理
                     */
                    R r = otherAction.$(currentIs, entryOs, unzipTimes, zipFileName, entryFileName);
                    rs.add(r);

                    // 打印日志信息
                    LogPrinter.printAfterOther(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource, stopwatch);

                } else {
                    // 打印日志信息
                    LogPrinter.printFilterLogs(unzipId, unzipTimes, zipFileName, entryFileName, zipLogLevel, logSource);

                    IOs.copy(currentIs, entryOs);
                }
                byteArrays = entryOs.toByteArrays();
            }
            return byteArrays;
        }
    }

    private static SuperACs getSuperAC(String entryFileName, Map<ArchiveFormat, SuperACs> reZipACMap) {
        /*
         * 这里的 entryFileName 已经是文件，而不是目录，目录在之前已经过滤掉了
         */
        PathInfo pathInfo = FilePath.info(entryFileName);
        FileName fileName = pathInfo.getFileName();

        ArchiveFormat archiveFormat = ArchiveFormat.of(fileName.ext1);
        boolean isMultiExtsFormat = ArchiveFormat.isMultiExtsFormat(archiveFormat); // 判断是否是多扩展名的格式
        // 单扩展名的格式
        if (!isMultiExtsFormat) archiveFormat = ArchiveFormat.of(fileName.ext);

        return reZipACMap.get(archiveFormat);
    }

    protected static String getUnzipId(int length, String unzipId) {
        if (S.isNotBlank(unzipId)) return unzipId;

        checkArgument(length < 2, "参数`length`必须 >= 2！");

        final Random random = new Random();
        char[] result = new char[length];
        // 第一位是字母
        result[0] = LETTERS[random.nextInt(LETTERS.length)];
        // 第二位是字母
        result[1] = LETTERS[random.nextInt(LETTERS.length)];

        // 后面都是数字
        for (int i = 2; i < length; i++) {
            result[i] = NUMBERS[random.nextInt(NUMBERS.length)];
        }

        return new String(result);
    }

    static Tuple2<Map<ArchiveFormat, SuperACs>, SuperACs> checkParameters(InputStream is, ArchiveFormat inputStreamType, List<? extends SuperACs> superACs) {
        checkHasNullNPE(args(is, inputStreamType), args("is", "inputStreamType"));
        checkEmpty(superACs, args("superACs"));

        Map<ArchiveFormat, SuperACs> superACMap = toSuperACMap(superACs);
        SuperACs superAC = superACMap.get(inputStreamType);
        checkArgument(superAC == null, "在参数`superACs`中未找到与`inputStreamType`相匹配 SuperAC 对象！");

        return Tuple.of(superACMap, superAC);
    }

    protected static Map<ArchiveFormat, SuperACs> toSuperACMap(List<? extends SuperACs> superACs) {
        Map<ArchiveFormat, SuperACs> superACMap = new HashMap<>();
        for (SuperACs superAC : superACs) {
            if (superAC == null) continue;
            superACMap.put(superAC.format(), superAC);
        }
        fillMap(superACMap);
        return Collections.unmodifiableMap(superACMap);
    }

    protected static Map<ArchiveFormat, SuperACs> toSuperACMap(Map<ArchiveFormat, SuperACs> map) {
        Map<ArchiveFormat, SuperACs> superACMap = new HashMap<>(map);
        fillMap(superACMap);
        return Collections.unmodifiableMap(superACMap);
    }

    private static void fillMap(Map<ArchiveFormat, SuperACs> superACMap) {
        fillMap(superACMap, TAR_GZ, TGZ);
        fillMap(superACMap, TAR_BZ2, TBZ2);
        fillMap(superACMap, TAR_LZ, TLZ);
        fillMap(superACMap, TAR_XZ, TXZ);
        fillMap(superACMap, TAR_ZST, TZST);
    }

    private static void fillMap(Map<ArchiveFormat, SuperACs> superACMap, ArchiveFormat format1, ArchiveFormat format2) {
        if (superACMap.containsKey(format1) && !superACMap.containsKey(format2)) superACMap.put(format2, superACMap.get(format1));
        else if (superACMap.containsKey(format2) && !superACMap.containsKey(format1)) superACMap.put(format1, superACMap.get(format2));
    }

    /**
     * 通过 归档文件格式 获取默认的 SuperAC
     *
     * @param archiveFormat 归档文件格式
     * @return 获取默认的 SuperAC
     * @since 0.3.2
     */
    public static SuperAC getSuperAC(ArchiveFormat archiveFormat) {
        switch (archiveFormat) {
            case SEVEN_ZIP:
                return Super7Zip.of();
            case BZIP2:
                return SuperBzip2.of();
            case GZIP:
                return SuperGzip.of();
            case TAR:
                return SuperTar.of();
            case TAR_BZ2:
            case TBZ2:
                return SuperTarBzip2.of();
            case TAR_GZ:
            case TGZ:
                return SuperTarGzip.of();
            case TAR_XZ:
            case TXZ:
                return SuperTarXz.of();
            case XZ:
                return SuperXz.of();
            case ZIP:
                return SuperZip.of();
            case TAR_ZST:
            case TZST:
                return SuperTarZstd.of();
            case ZSTD:
                return SuperZstd.of();
            default:
                return null;
        }
    }


    /**
     * 获取所有支持的默认的SuperAC实例
     *
     * @return 所有支持的默认的SuperAC实例
     * @since 0.3.2
     */
    public static List<SuperACs> allSupportedSuperACs() {
        List<SuperACs> superACs = new ArrayList<>();
        superACs.add(Super7Zip.of());
        superACs.add(SuperBzip2.of());
        superACs.add(SuperGzip.of());
        superACs.add(SuperTar.of());
        superACs.add(SuperTarBzip2.of());
        superACs.add(SuperTarGzip.of());
        superACs.add(SuperTarXz.of());
        superACs.add(SuperXz.of());
        superACs.add(SuperZip.of());
        superACs.add(SuperTarZstd.of());
        superACs.add(SuperZstd.of());
        return superACs;
    }

    /**
     * 获取所有支持的默认的SuperAC实例（带密码版本）。<br>
     * 与 {@link #allSupportedSuperACs()} 的区别：ZIP 格式改用 {@link SuperZipProtected}（zip4j 流式实现），
     * 7Z 格式的 {@link Super7Zip} 挂载密码提供者，从而支持嵌套解压/重压缩 ZipCrypto 与 AES 加密的 ZIP、
     * AES-256 加密的 7Z，密码按文件名从 {@link PasswordProvider} 中匹配获取。<br>
     * <b>注意：</b>{@link SuperZipProtected} 为 zip4j 实现，{@link com.iofairy.rainforest.zip.attr.ZipInputProperty}
     * 中 commons-compress 特有的参数（useUnicodeExtraFields、allowStoredEntriesWithDataDescriptor、skipSplitSig）不再生效，仅 fileNameEncoding 生效；
     * 密码未匹配到（{@code null}）时，普通无加密的 ZIP 仍可正常解压
     *
     * @param passwordProvider 压缩包密码提供者（解压与重压缩共用）
     * @return 所有支持的默认的SuperAC实例（带密码版本）
     * @since 0.7.2
     */
    public static List<SuperACs> allSupportedSuperACs(PasswordProvider passwordProvider) {
        return allSupportedSuperACs(passwordProvider, passwordProvider);
    }

    /**
     * 获取所有支持的默认的SuperAC实例（带密码版本，解压与重压缩可分别指定密码提供者）。<br>
     * 与 {@link #allSupportedSuperACs(PasswordProvider)} 相同，仅解压/重压缩的密码提供者可分别指定
     *
     * @param unzipPasswordProvider 解压时的密码提供者
     * @param reZipPasswordProvider 重压缩时的密码提供者
     * @return 所有支持的默认的SuperAC实例（带密码版本）
     * @see #allSupportedSuperACs(PasswordProvider)
     * @since 0.7.2
     */
    public static List<SuperACs> allSupportedSuperACs(PasswordProvider unzipPasswordProvider, PasswordProvider reZipPasswordProvider) {
        List<SuperACs> superACs = new ArrayList<>();
        superACs.add(Super7Zip.of(null, null, null, unzipPasswordProvider, reZipPasswordProvider));
        superACs.add(SuperBzip2.of());
        superACs.add(SuperGzip.of());
        superACs.add(SuperTar.of());
        superACs.add(SuperTarBzip2.of());
        superACs.add(SuperTarGzip.of());
        superACs.add(SuperTarXz.of());
        superACs.add(SuperXz.of());
        superACs.add(SuperZipProtected.of(null, null, null, unzipPasswordProvider, reZipPasswordProvider));
        superACs.add(SuperTarZstd.of());
        superACs.add(SuperZstd.of());
        return superACs;
    }

    /**
     * 向TAR输出流中写入数据
     *
     * @param zos           TarArchiveOutputStream
     * @param entryFileName entry文件名
     * @param byteArrays    byte数组
     * @param entrySize     entry大小
     * @since 0.5.6
     */
    public static void putTarArchiveEntry(TarArchiveOutputStream zos, String entryFileName, byte[][] byteArrays, long entrySize) {
        Throwable suppressed = null;
        try {
            TarArchiveEntry tarArchiveEntry = getTarArchiveEntry(entryFileName, entrySize);
            zos.putArchiveEntry(tarArchiveEntry);
            if (byteArrays != null && entrySize != 0) {
                for (byte[] bytes : byteArrays) {
                    zos.write(bytes);
                }
            }
        } catch (Throwable e) {
            suppressed = e;
            O.sneakyThrows(e);
        } finally {
            closeArchiveEntry(zos, suppressed);
        }
    }

    /**
     * 判断 tar 条目是否为链接及特殊条目（符号链接/硬链接/FIFO/字符设备/块设备）
     *
     * @param entry tar 条目
     * @return {@code true} 是链接及特殊条目；{@code false} 不是（普通文件/目录等）
     * @since 0.7.2
     */
    public static boolean isTarLinkEntry(TarArchiveEntry entry) {
        return entry.isSymbolicLink() || entry.isLink() || entry.isFIFO() || entry.isCharacterDevice() || entry.isBlockDevice();
    }

    /**
     * 向TAR输出流中写入链接及特殊条目（符号链接/硬链接/FIFO/字符设备/块设备），<br>
     * 保留 tar 头的链接语义（linkFlag + linkName）原样写出，不降级为 0 字节普通文件
     *
     * @param zos           TarArchiveOutputStream
     * @param entryFileName entry文件名
     * @param linkFlag      tar 头的链接标记
     * @param linkName      链接目标名
     * @since 0.7.2
     */
    public static void putTarLinkArchiveEntry(TarArchiveOutputStream zos, String entryFileName, byte linkFlag, String linkName) {
        Throwable suppressed = null;
        try {
            TarArchiveEntry linkEntry = new TarArchiveEntry(entryFileName, linkFlag);
            linkEntry.setLinkName(linkName);
            zos.putArchiveEntry(linkEntry);
        } catch (Throwable e) {
            suppressed = e;
            O.sneakyThrows(e);
        } finally {
            closeArchiveEntry(zos, suppressed);
        }
    }

    public static void closeArchiveEntry(ArchiveOutputStream<? extends ArchiveEntry> zos, Throwable suppressed) {
        try {
            zos.closeArchiveEntry();
        } catch (Throwable e) {
            if (suppressed != null) {
                e.addSuppressed(suppressed);
            }
            O.sneakyThrows(e);
        }
    }

    private static TarArchiveEntry getTarArchiveEntry(String entryFileName, long entrySize) {
        TarArchiveEntry archiveEntry = new TarArchiveEntry(entryFileName);
        archiveEntry.setSize(entrySize);
        return archiveEntry;
    }


    protected static void setZstdOutputStreamOptions(ZstdOutputStream zos, ZstdOutputProperty outputProperty) throws IOException {
        zos.setChecksum(outputProperty.isUseChecksums());
        zos.setCloseFrameOnFlush(outputProperty.isCloseFrameOnFlush());
        if (outputProperty.getDict() != null) zos.setDict(outputProperty.getDict());
        if (outputProperty.getDictCompress() != null) zos.setDict(outputProperty.getDictCompress());
        if (outputProperty.getLevel() != null) zos.setLevel(outputProperty.getLevel());
        if (outputProperty.getLongDistanceMatching() != null) zos.setLong(outputProperty.getLongDistanceMatching());
        if (outputProperty.getWorkers() != null) zos.setWorkers(outputProperty.getWorkers());
        if (outputProperty.getOverlapLog() != null) zos.setOverlapLog(outputProperty.getOverlapLog());
        if (outputProperty.getJobSize() != null) zos.setJobSize(outputProperty.getJobSize());
        if (outputProperty.getTargetLength() != null) zos.setTargetLength(outputProperty.getTargetLength());
        if (outputProperty.getMinMatch() != null) zos.setMinMatch(outputProperty.getMinMatch());
        if (outputProperty.getSearchLog() != null) zos.setSearchLog(outputProperty.getSearchLog());
        if (outputProperty.getChainLog() != null) zos.setChainLog(outputProperty.getChainLog());
        if (outputProperty.getHashLog() != null) zos.setHashLog(outputProperty.getHashLog());
        if (outputProperty.getWindowLog() != null) zos.setWindowLog(outputProperty.getWindowLog());
        if (outputProperty.getStrategy() != null) zos.setStrategy(outputProperty.getStrategy());
    }

    protected static void setZstdInputStreamOptions(ZstdInputStream zipis, ZstdInputProperty inputProperty) throws IOException {
        zipis.setContinuous(inputProperty.isContinuous());
        zipis.setRefMultipleDDicts(inputProperty.isUseMultiple());
        if (inputProperty.getDict() != null) zipis.setDict(inputProperty.getDict());
        if (inputProperty.getDictDecompress() != null) zipis.setDict(inputProperty.getDictDecompress());
        if (inputProperty.getWindowLogMax() != null) zipis.setLongMax(inputProperty.getWindowLogMax());
    }


    protected static ZipModel getZipModel(ZipModel zipModel) {
        /*
         * ZipModel 在压缩时，不能重复使用，所以这里会 new 一个新的，如果重复使用，压缩包会出错。
         */
        ZipModel model = new ZipModel();
        model.setZip64Format(zipModel.isZip64Format());
        return model;
    }

    protected static ZipParameters getParameters(ZipParameters defaultZipParameters, String entryFileName, boolean encrypted) {
        ZipParameters zipParameters = new ZipParameters(defaultZipParameters);
        zipParameters.setFileNameInZip(entryFileName);
        zipParameters.setEncryptFiles(encrypted);
        zipParameters.setEncryptionMethod(defaultZipParameters.getEncryptionMethod());
        return zipParameters;
    }

    protected static void closeZipEntry(ZipOutputStream zos, Throwable suppressed) {
        try {
            zos.closeEntry();
        } catch (Throwable e) {
            if (suppressed != null) {
                e.addSuppressed(suppressed);
            }
            O.sneakyThrows(e);
        }
    }

    protected static void closeSevenZEntry(SevenZOutputFile zos, Throwable suppressed) {
        try {
            zos.closeArchiveEntry();
        } catch (Throwable e) {
            if (suppressed != null) {
                e.addSuppressed(suppressed);
            }
            O.sneakyThrows(e);
        }
    }

    protected static String fileNameInGzip(GzipCompressorInputStream gcis, String gzipFileName, GzipInputProperty gzipInputProperty) {
        Charset inputFromCharset = Charset.forName(gzipInputProperty.getFileNameEncoding1());
        Charset inputToCharset = Charset.forName(gzipInputProperty.getFileNameEncoding2());
        String filename = gcis == null ? null : gcis.getMetaData().getFileName();
        if (G.isEmpty(filename)) {
            return ZipKit.getUncompressedName(gzipFileName, ArchiveFormat.GZIP);
        } else {
            return new String(filename.getBytes(inputFromCharset), inputToCharset);
        }
    }


    protected static SevenZFile.Builder getSevenZFileBuilder(SevenZipInputProperty sevenZipInputProperty,
                                                             SeekableByteChannel seekableByteChannel,
                                                             char[] password) {
        /*
         SevenZFile.Builder 是可变对象且非线程安全，这里每次调用都新建一个，
         不复用用户保存在 SevenZipInputProperty 中的共享对象，避免并发时 channel/password 互相覆盖导致串包。
         定制项由 SevenZipInputProperty 的独立字段提供（null 表示使用 Builder 默认值）。
         */
        SevenZFile.Builder builder = SevenZFile.builder()
                .setSeekableByteChannel(seekableByteChannel)
                .setPassword(password);
        if (sevenZipInputProperty.getUseDefaultNameForUnnamedEntries() != null)
            builder.setUseDefaultNameForUnnamedEntries(sevenZipInputProperty.getUseDefaultNameForUnnamedEntries());
        if (sevenZipInputProperty.getTryToRecoverBrokenArchives() != null)
            builder.setTryToRecoverBrokenArchives(sevenZipInputProperty.getTryToRecoverBrokenArchives());
        if (sevenZipInputProperty.getDefaultName() != null)
            builder.setDefaultName(sevenZipInputProperty.getDefaultName());
        if (sevenZipInputProperty.getMaxMemoryLimitKiB() != null)
            builder.setMaxMemoryLimitKiB(sevenZipInputProperty.getMaxMemoryLimitKiB());
        return builder;
    }

    protected static GzipParameters getGzipParameters(GzipOutputProperty gzipOutputProperty, String entryFileName) {
        Charset outputFromCharset = Charset.forName(gzipOutputProperty.getFileNameEncoding2());
        Charset outputToCharset = Charset.forName(gzipOutputProperty.getFileNameEncoding1());
        GzipParameters src = gzipOutputProperty.getGzipParameters();
        String fileNameInGzip = new String(entryFileName.getBytes(outputFromCharset), outputToCharset);

        /*
         逐字段拷贝一份新的 GzipParameters，不修改用户配置在 GzipOutputProperty 中的共享对象，
         避免多线程共享 SuperGzip 实例时，并发 reZip 导致 gzip 内嵌文件名互相串包
         */
        GzipParameters gzipParameters = GzipOutputProperty.copyGzipParameters(src);
        gzipParameters.setFileName(fileNameInGzip);
        return gzipParameters;
    }


    /**
     * 检查文件名是否存在路径遍历攻击风险。<br>
     * 判定规则：<br>
     * <ul>
     * <li>绝对路径：Unix 根路径（以 {@code /} 或 {@code \} 开头）、Windows 盘符路径（如 {@code C:}、{@code D:\} 开头）</li>
     * <li>相对路径遍历：按 {@code /} 和 {@code \} 两种分隔符切分路径段后，任一路径段为 {@code ..}，
     * 覆盖 {@code ../}、{@code ..\}、{@code ..}（纯两点）、{@code a/..}（结尾无分隔符）、{@code a/../b} 等全部形态</li>
     * </ul>
     *
     * @param fileName 待检查的文件名（可能来自压缩包条目）
     * @return {@code true} 存在路径遍历风险； {@code false} 安全
     * @since 0.6.1
     */
    public static boolean hasPathTraversalRisk(String fileName) {
        if (fileName == null) return false;

        /* 绝对路径：Unix 根路径或 Windows 盘符路径 */
        if (fileName.startsWith("/") || fileName.startsWith("\\")) return true;
        if (fileName.length() >= 2 && fileName.charAt(1) == ':' && Character.isLetter(fileName.charAt(0))) return true;

        /* 相对路径遍历：任一路径段为 ".." 即有风险 */
        String[] segments = fileName.split("[/\\\\]");
        for (String segment : segments) {
            if ("..".equals(segment)) return true;
        }
        return false;
    }


    /**
     * 将负数的解压层级（-1 表示无限解压）强制限制为 {@link #MAX_UNZIP_LEVEL} 层
     *
     * @param unzipLevel  传给下一层压缩包的解压层级
     * @param unzipId     解压ID，用于日志记录
     * @param unzipTimes  压缩包的第几层
     * @param zipFileName 压缩包文件名
     * @param zipLogLevel 解压缩日志等级
     * @param logSource   日志来源
     * @return 限制后的解压层级
     */
    protected static int limitUnzipLevel(int unzipLevel,
                                         String unzipId,
                                         int unzipTimes,
                                         String zipFileName,
                                         ZipLogLevel zipLogLevel,
                                         String logSource) {
        if (unzipLevel < 0 || unzipLevel > MAX_UNZIP_LEVEL) {
            LogPrinter.printUnzipLevelLimitLogs(unzipId, unzipTimes, zipFileName, zipLogLevel, logSource, unzipLevel, MAX_UNZIP_LEVEL);
            return MAX_UNZIP_LEVEL;
        }
        return unzipLevel;
    }


}
