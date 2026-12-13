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

import com.iofairy.time.Stopwatch;
import com.iofairy.falcon.zip.ArchiveFormat;
import com.iofairy.lambda.*;
import com.iofairy.rainforest.zip.base.*;
import com.iofairy.rainforest.zip.error.SuperACException;
import com.iofairy.tcf.Close;
import com.iofairy.tuple.Tuple2;
import net.lingala.zip4j.exception.ZipException;
import org.apache.commons.compress.PasswordRequiredException;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.*;

/**
 * Super <b>AC</b> (<b>Archiver</b> and <b>Compressor</b>)<br>
 * 超级归档和压缩器<br>
 * <br>
 * 本接口是对外的静态门面：解压、重压缩请使用本接口提供的静态方法。<br>
 * 自定义压缩格式的支持，请继承 {@link SuperACs} 并注册到 {@link SuperACs#allSupportedSuperACs()} 中使用。
 *
 * <p><b>非线程安全提示：</b>各实现类实例本身无状态、<b>可以跨线程复用</b>；但实例内部持有的默认配置对象（attr 包下的 Input/OutputProperty）是共享引用，<b>使用期间不得并发修改</b>。跨线程传递配置时，建议为每次解压/压缩使用独立的配置实例（可通过 attr 类的 {@code clone()} 复制）。</p>
 *
 * @since 0.2.0
 */
public interface SuperAC {
    ArchiveFormat format();

    /**
     * 压缩包解压并处理文件（自动解压）<br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     *
     * @param is                输入流
     * @param inputStreamType   输入流是什么类型的压缩包
     * @param zipFileName       压缩包文件名
     * @param unzipLevel        解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link SuperACs#MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param unzipFilter       内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter       除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipFilter 压缩包解压缩前的Action前的过滤器，为{@code null}则<b>都不处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipAction 解压之前的操作 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param otherAction       非压缩包的处理逻辑 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param zipLogLevel       解压缩日志等级
     * @param superACs          支持哪些类型的压缩/解压处理器（必须包含参数{@code inputStreamType}指定的压缩处理器）
     * @param <R>               Action返回值类型
     * @return 返回任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception                处理过程可能抛异常
     * @throws IllegalArgumentException 在 {@code superACs}中未找到与{@code inputStreamType}相匹配 superAC
     */
    static <R> List<R> unzip(final InputStream is,
                             final ArchiveFormat inputStreamType,
                             String zipFileName,
                             int unzipLevel,
                             PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                             PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                             PT3<? super Integer, ? super String, ? super String, Exception> beforeUnzipFilter,
                             RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> beforeUnzipAction,
                             RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> otherAction,
                             ZipLogLevel zipLogLevel,
                             List<? extends SuperACs> superACs
    ) throws Exception {
        if (zipFileName == null) zipFileName = "";

        String unzipId = SuperACs.getUnzipId(7, null);

        try {
            Tuple2<Map<ArchiveFormat, SuperACs>, SuperACs> tuple = SuperACs.checkParameters(is, inputStreamType, superACs);
            Map<ArchiveFormat, SuperACs> superACMap = tuple._1;
            SuperACs superAC = tuple._2;

            /*
             * 打印最外层压缩包日志信息（解压前）
             */
            Stopwatch stopwatch = Stopwatch.run();
            String logSource = SuperAC.class.getSimpleName() + ".unzip()";

            unzipLevel = SuperACs.limitUnzipLevel(unzipLevel, unzipId, 0, zipFileName, zipLogLevel, logSource);

            LogPrinter.printBeforeUnzip(unzipId, zipFileName, zipLogLevel, logSource);
            /*
             * 压缩包处理
             */
            List<R> unzip = superAC.unzip(is, null, zipFileName, SuperACs.INIT_UNZIP_TIMES, unzipLevel, unzipFilter,
                    otherFilter, beforeUnzipFilter, beforeUnzipAction, otherAction, zipLogLevel, superACMap, null);
            /*
             * 打印最外层压缩包日志信息（解压后）
             */
            LogPrinter.printAfterUnzip(unzipId, zipFileName, zipLogLevel, logSource, stopwatch);

            return unzip;
        } catch (PasswordRequiredException e) {
            throw new SuperACException(e, "【unzip()】解压时<未找到或未提供对应的密码>或<密码不正确>！！！解压ID：[${unzipId}]，解压文件【${zipFileName}】。", unzipId, zipFileName);
        } catch (Throwable e) {
            String message;
            if (e instanceof ZipException && e.getMessage().equals("Wrong password!")) {
                message = "【unzip()】解压时<未找到或未提供对应的密码>或<密码不正确>！！！解压ID：[${unzipId}]，解压文件【${zipFileName}】。";
            } else {
                message = "【unzip()】解压ID：[${unzipId}]，解压【${zipFileName}】异常！";
            }
            throw new SuperACException(e, message, unzipId, zipFileName);
        } finally {
            Close.close(is);
        }

    }

    /**
     * 压缩包解压并处理文件<b>（快速自动解压，更节约内存）</b><br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     *
     * @param is              输入流
     * @param inputStreamType 输入流是什么类型的压缩包
     * @param zipFileName     压缩包文件名
     * @param unzipLevel      解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link SuperACs#MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param unzipFilter     内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter     除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherAction     非压缩包的处理逻辑 {@code RT5<InputStream, Integer, String, String, Set<AutoCloseable>, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 外部调用者需要程序自动关闭的资源集合, 返回值)}<br>
     *                        <u><b>外部调用者需要程序自动关闭的资源集合：</b>外部调用者有自己需要关闭的资源，这些资源通常引用了内部的InputStream，为了避免将内部的InputStream关闭，则需要将InputStream复制一份，再关闭。但这会极大影响性能。
     *                        为了提高性能，外部调用者可以不必自己关闭资源，将需要关闭的资源添加进{@code Set<AutoCloseable>}，交由程序内部来进行关闭。</u>
     * @param zipLogLevel     解压缩日志等级
     * @param superACs        支持哪些类型的压缩/解压处理器（必须包含参数{@code inputStreamType}指定的压缩处理器）
     * @param <R>             Action返回值类型
     * @return 返回任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception                处理过程可能抛异常
     * @throws IllegalArgumentException 在 {@code superACs}中未找到与{@code inputStreamType}相匹配 superAC
     * @since 0.3.2
     */
    static <R> List<R> unzipFast(final InputStream is,
                                 final ArchiveFormat inputStreamType,
                                 String zipFileName,
                                 int unzipLevel,
                                 PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                 PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                 RT5<InputStream, ? super Integer, ? super String, ? super String, ? super Set<AutoCloseable>, ? extends R, Exception> otherAction,
                                 ZipLogLevel zipLogLevel,
                                 List<? extends SuperACs> superACs
    ) throws Exception {
        if (zipFileName == null) zipFileName = "";

        String unzipId = SuperACs.getUnzipId(7, null);

        Set<AutoCloseable> closeables = new LinkedHashSet<>();


        try {
            Tuple2<Map<ArchiveFormat, SuperACs>, SuperACs> tuple = SuperACs.checkParameters(is, inputStreamType, superACs);
            Map<ArchiveFormat, SuperACs> superACMap = tuple._1;
            SuperACs superAC = tuple._2;

            /*
             * 打印最外层压缩包日志信息（解压前）
             */
            Stopwatch stopwatch = Stopwatch.run();
            String logSource = SuperAC.class.getSimpleName() + ".unzipFast()";

            unzipLevel = SuperACs.limitUnzipLevel(unzipLevel, unzipId, 0, zipFileName, zipLogLevel, logSource);

            LogPrinter.printBeforeUnzip(unzipId, zipFileName, zipLogLevel, logSource);
            /*
             * 压缩包处理
             */
            List<R> unzip = superAC.unzipFast(is, null, zipFileName, SuperACs.INIT_UNZIP_TIMES, unzipLevel,
                    unzipFilter, otherFilter, otherAction, zipLogLevel, superACMap, closeables, null);
            /*
             * 打印最外层压缩包日志信息（解压后）
             */
            LogPrinter.printAfterUnzip(unzipId, zipFileName, zipLogLevel, logSource, stopwatch);

            return unzip;
        } catch (PasswordRequiredException e) {
            throw new SuperACException(e, "【unzipFast()】解压时<未找到或未提供对应的密码>或<密码不正确>！！！解压ID：[${unzipId}]，解压文件【${zipFileName}】。", unzipId, zipFileName);
        } catch (Throwable e) {
            String message;
            if (e instanceof ZipException && e.getMessage().equals("Wrong password!")) {
                message = "【unzipFast()】解压时<未找到或未提供对应的密码>或<密码不正确>！！！解压ID：[${unzipId}]，解压文件【${zipFileName}】。";
            } else {
                message = "【unzipFast()】解压ID：[${unzipId}]，解压【${zipFileName}】异常！";
            }
            throw new SuperACException(e, message, unzipId, zipFileName);
        } finally {
            closeables.add(is);
            Close.closeAll(closeables);
        }

    }

    /**
     * 解压处理压缩包中的文件并重新打包压缩（自动解压缩）<br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     *
     * @param is              输入流
     * @param inputStreamType 输入流是什么类型的压缩包
     * @param zipFileName     压缩包文件名
     * @param unzipLevel      解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link SuperACs#MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param unzipFilter     内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter     除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherAction     非压缩包的处理逻辑 {@code RT5<InputStream, OutputStream, Integer, String, String, R, Exception>
     *                        (压缩之后文件流, 处理完文件的输出流，压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}<b>（处理完后，一定要写入所提供的输出流中 OutputStream）</b>
     * @param zipLogLevel     解压缩日志等级
     * @param superACs        支持哪些类型的压缩/解压处理器（必须包含参数{@code inputStreamType}指定的压缩处理器）
     * @param <R>             Action返回值类型
     * @return 返回 压缩后的字节流数组 以及 任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception 处理过程可能抛异常
     */
    static <R> ZipResult<R> reZip(final InputStream is,
                                  final ArchiveFormat inputStreamType,
                                  final String zipFileName,
                                  int unzipLevel,
                                  PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                  PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                  RT5<InputStream, OutputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> otherAction,
                                  ZipLogLevel zipLogLevel,
                                  List<? extends SuperACs> superACs
    ) throws Exception {
        return reZip(is, inputStreamType, zipFileName, unzipLevel, null, null, unzipFilter, otherFilter, null,
                null, null, null, null, null, null, otherAction, zipLogLevel, superACs);
    }

    /**
     * 解压处理压缩包中的文件并重新打包压缩（自动解压缩）<br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     *
     * @param is                输入流
     * @param inputStreamType   输入流是什么类型的压缩包
     * @param zipFileName       压缩包文件名
     * @param unzipLevel        解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link SuperACs#MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
     * @param unzipFilter       内部压缩包的是否解压的过滤器，为{@code null}则<b>都解压</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param otherFilter       除压缩包以外的文件是否处理的过滤器，为{@code null}则<b>都处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipFilter 压缩包解压缩前的Action的过滤器，为{@code null}则<b>都不处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param afterZipFilter    压缩包重压缩后的Action的过滤器，为{@code null}则<b>都不处理</b>， {@code PT3<Integer, String, String, Exception>(压缩包的第几层, 父压缩包的文件名，当前内部文件的名称)}
     * @param beforeUnzipAction 解压之前的操作 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param afterZipAction    压缩之后的操作 {@code RT4<InputStream, Integer, String, String, R, Exception>(解压之前文件流, 压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}
     * @param otherAction       非压缩包的处理逻辑 {@code RT5<InputStream, OutputStream, Integer, String, String, R, Exception>
     *                          (压缩之后文件流, 处理完文件的输出流，压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}<b>（处理完后，一定要写入所提供的输出流中 OutputStream）</b>
     * @param zipLogLevel       解压缩日志等级
     * @param superACs          支持哪些类型的压缩/解压处理器（必须包含参数{@code inputStreamType}指定的压缩处理器）
     * @param <R>               Action返回值类型
     * @return 返回 压缩后的字节流数组 以及 任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception 处理过程可能抛异常
     */
    static <R> ZipResult<R> reZip(final InputStream is,
                                  final ArchiveFormat inputStreamType,
                                  final String zipFileName,
                                  final int unzipLevel,
                                  PT3<? super Integer, ? super String, ? super String, Exception> unzipFilter,
                                  PT3<? super Integer, ? super String, ? super String, Exception> otherFilter,
                                  PT3<? super Integer, ? super String, ? super String, Exception> beforeUnzipFilter,
                                  PT3<? super Integer, ? super String, ? super String, Exception> afterZipFilter,
                                  RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> beforeUnzipAction,
                                  RT4<InputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> afterZipAction,
                                  RT5<InputStream, OutputStream, ? super Integer, ? super String, ? super String, ? extends R, Exception> otherAction,
                                  ZipLogLevel zipLogLevel,
                                  List<? extends SuperACs> superACs
    ) throws Exception {
        return reZip(is, inputStreamType, zipFileName, unzipLevel, null, null, unzipFilter, otherFilter, beforeUnzipFilter,
                afterZipFilter, null, null, null, beforeUnzipAction, afterZipAction, otherAction, zipLogLevel, superACs);
    }

    /**
     * 解压处理压缩包中的文件并重新打包压缩（自动解压缩）<br>
     * <br>
     * <b>注：</b><br>
     * <ul>
     * <li><b>方法内部会自动关闭 InputStream 输入流，因为内部会有包装此 InputStream 的其他流需要关闭</b>
     * <li><b>方法内部提供或产生的流都不需要外部调用者关闭，否则可能报错或产生预期之外的结果。只有调用者自己创建的流才需要关闭</b>
     * </ul>
     *
     * @param is                输入流
     * @param inputStreamType   输入流是什么类型的压缩包
     * @param zipFileName       压缩包文件名
     * @param unzipLevel        解压层级。-1：无限解压，碰到压缩包就解压（-1 或超过 {@link SuperACs#MAX_UNZIP_LEVEL} 的层级均被强制限制为 {@link SuperACs#MAX_UNZIP_LEVEL} 层，防止自嵌套压缩包（zip quine）导致的无限递归）；0：只解压<b>当前压缩包</b>，不解压内部压缩包；&gt;=1：对内部压缩包的解压次数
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
     * @param otherAction       非压缩包的处理逻辑 {@code RT5<InputStream, OutputStream, Integer, String, String, R, Exception>
     *                          (压缩之后文件流, 处理完文件的输出流，压缩包的第几层, 父压缩包的文件名，当前内部文件的名称, 返回值)}<b>（处理完后，一定要写入所提供的输出流中 OutputStream）</b>
     * @param zipLogLevel       解压缩日志等级
     * @param superACs          支持哪些类型的压缩/解压处理器（必须包含参数{@code inputStreamType}指定的压缩处理器）
     * @param <R>               Action返回值类型
     * @return 返回 压缩后的字节流数组 以及 任意你想返回的内容，便于你在lambda表达式外进行操作
     * @throws Exception                处理过程可能抛异常
     * @throws IllegalArgumentException 在 {@code superACs}中未找到与{@code inputStreamType}相匹配 superAC
     */
    static <R> ZipResult<R> reZip(final InputStream is,
                                  final ArchiveFormat inputStreamType,
                                  String zipFileName,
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
                                  List<? extends SuperACs> superACs
    ) throws Exception {
        if (zipFileName == null) zipFileName = "";

        String unzipId = SuperACs.getUnzipId(7, null);

        try {
            Tuple2<Map<ArchiveFormat, SuperACs>, SuperACs> tuple = SuperACs.checkParameters(is, inputStreamType, superACs);
            Map<ArchiveFormat, SuperACs> superACMap = tuple._1;
            SuperACs superAC = tuple._2;

            /*
             * 打印最外层压缩包日志信息（解压前）
             */
            Stopwatch stopwatch = Stopwatch.run();
            String logSource = SuperAC.class.getSimpleName() + ".reZip()";

            unzipLevel = SuperACs.limitUnzipLevel(unzipLevel, unzipId, 0, zipFileName, zipLogLevel, logSource);

            LogPrinter.printBeforeUnzip(unzipId, zipFileName, zipLogLevel, logSource);
            /*
             * 压缩包处理
             */
            ZipResult<R> zipResult = superAC.reZip(is, null, zipFileName, SuperACs.INIT_UNZIP_TIMES, unzipLevel, addFileFilter, deleteFileFilter, unzipFilter, otherFilter, beforeUnzipFilter,
                    afterZipFilter, addFilesAction, addBytesAction, deleteFileAction, beforeUnzipAction, afterZipAction, otherAction, zipLogLevel, superACMap, null);

            long byteLength = 0;
            if (zipResult.getBytes() != null) {
                for (byte[] bytes : zipResult.getBytes()) {
                    byteLength += bytes.length;
                }
            }
            /*
             * 打印最外层压缩包日志信息（解压后）
             */
            LogPrinter.printAfterReZip(unzipId, zipFileName, zipLogLevel, logSource, stopwatch, byteLength);

            return zipResult;
        } catch (PasswordRequiredException e) {
            throw new SuperACException(e, "【reZip()】解压时<未找到或未提供对应的密码>或<密码不正确>！！！解压ID：[${unzipId}]，解压文件【${zipFileName}】。", unzipId, zipFileName);
        } catch (Throwable e) {
            String message;
            if (e instanceof ZipException && e.getMessage().equals("Wrong password!")) {
                message = "【reZip()】解压时<未找到或未提供对应的密码>或<密码不正确>！！！解压ID：[${unzipId}]，解压文件【${zipFileName}】。";
            } else {
                message = "【reZip()】解压ID：[${unzipId}]，解压【${zipFileName}】异常！";
            }
            throw new SuperACException(e, message, unzipId, zipFileName);
        } finally {
            Close.close(is);
        }

    }


}
