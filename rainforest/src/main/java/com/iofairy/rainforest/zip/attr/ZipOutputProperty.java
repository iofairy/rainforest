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
package com.iofairy.rainforest.zip.attr;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;
import net.lingala.zip4j.model.Zip4jConfig;
import net.lingala.zip4j.model.ZipModel;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import net.lingala.zip4j.util.InternalZipConstants;
import org.apache.commons.compress.archivers.zip.Zip64Mode;

import java.nio.charset.Charset;
import java.nio.charset.UnsupportedCharsetException;
import java.util.ArrayList;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;

/**
 * ZIP压缩时的属性设置
 *
 * <p><b>非线程安全提示：</b>本配置实例的字段是可变的，<b>不建议跨线程共享同一个配置实例</b>；若必须共享，请确保在使用期间不修改任何字段（包括嵌套的可变对象）。可通过 {@link #clone()} 复制一份独立配置。</p>
 *
 * @since 0.0.3
 */
@Getter
@ToString
public class ZipOutputProperty implements ArchiveOutputProperty, Cloneable {
    /**
     * Compression level for next entry.
     */
    @Setter
    @Accessors(chain = true)
    private int level = Deflater.DEFAULT_COMPRESSION;
    /**
     * Default compression method for next entry.
     */
    @Setter
    @Accessors(chain = true)
    private int method = ZipEntry.DEFLATED;
    /**
     * 64位压缩模式
     */
    private Zip64Mode zip64Mode = Zip64Mode.AlwaysWithCompatibility;
    /**
     * 文件名编码
     */
    private String fileNameEncoding = "GBK";
    /**
     * zip4j 库 ZipParameters
     */
    private ZipParameters zipParameters = new ZipParameters();
    /**
     * zip4j 库 Zip4jConfig
     */
    private Zip4jConfig zip4jConfig = new Zip4jConfig(
            Charset.forName(fileNameEncoding),
            InternalZipConstants.BUFF_SIZE,
            InternalZipConstants.USE_UTF8_FOR_PASSWORD_ENCODING_DECODING);
    /**
     * zip4j 库 zipModel
     */
    private ZipModel zipModel = new ZipModel();


    public ZipOutputProperty() {
        zipParameters.setEncryptionMethod(EncryptionMethod.ZIP_STANDARD);
        zipModel.setZip64Format(zip64Mode != Zip64Mode.Never);
    }

    public static ZipOutputProperty of() {
        return new ZipOutputProperty();
    }

    public ZipOutputProperty setZip64Mode(Zip64Mode zip64Mode) {
        if (zip64Mode != null) {
            this.zip64Mode = zip64Mode;
            zipModel.setZip64Format(zip64Mode != Zip64Mode.Never);
        }
        return this;
    }

    public ZipOutputProperty setFileNameEncoding(String fileNameEncoding) {
        if (!Charset.isSupported(fileNameEncoding)) throw new UnsupportedCharsetException(fileNameEncoding);

        this.fileNameEncoding = fileNameEncoding;
        this.zip4jConfig = new Zip4jConfig(
                Charset.forName(fileNameEncoding),
                zip4jConfig.getBufferSize(),
                zip4jConfig.isUseUtf8CharsetForPasswords());
        return this;
    }

    public ZipOutputProperty setZipParameters(ZipParameters zipParameters) {
        if (zipParameters != null) {
            this.zipParameters = zipParameters;
        }
        return this;
    }

    public ZipOutputProperty setZip4jConfig(Zip4jConfig zip4jConfig) {
        if (zip4jConfig != null) {
            this.zip4jConfig = zip4jConfig;
        }
        return this;
    }

    public ZipOutputProperty setZipModel(ZipModel zipModel) {
        if (zipModel != null) {
            this.zipModel = zipModel;
        }
        return this;
    }

    /**
     * 克隆当前配置对象（深拷贝）。<br>
     * 可变字段均复制为独立对象：{@code zipParameters} 通过 zip4j 拷贝构造复制、{@code zip4jConfig} 由字段重建、
     * {@code zipModel} 逐字段复制（嵌套的 LocalFileHeader、CentralDirectory 等对象无拷贝构造，仍为共享引用，建议克隆后按需整体替换）。<br>
     * 其余不可变字段（String、枚举等）由 {@code super.clone()} 直接拷贝
     *
     * @return 克隆出的新配置对象
     */
    @Override
    public ZipOutputProperty clone() {
        try {
            ZipOutputProperty copy = (ZipOutputProperty) super.clone();
            copy.zipParameters = new ZipParameters(this.zipParameters);
            copy.zip4jConfig = new Zip4jConfig(this.zip4jConfig.getCharset(),
                    this.zip4jConfig.getBufferSize(),
                    this.zip4jConfig.isUseUtf8CharsetForPasswords());
            copy.zipModel = copyZipModel(this.zipModel);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    private static ZipModel copyZipModel(ZipModel src) {
        ZipModel copy = new ZipModel();
        copy.setLocalFileHeaders(src.getLocalFileHeaders() == null ? null : new ArrayList<>(src.getLocalFileHeaders()));
        copy.setDataDescriptors(src.getDataDescriptors() == null ? null : new ArrayList<>(src.getDataDescriptors()));
        copy.setCentralDirectory(src.getCentralDirectory());
        copy.setEndOfCentralDirectoryRecord(src.getEndOfCentralDirectoryRecord());
        copy.setArchiveExtraDataRecord(src.getArchiveExtraDataRecord());
        copy.setSplitArchive(src.isSplitArchive());
        copy.setZipFile(src.getZipFile());
        copy.setZip64EndOfCentralDirectoryLocator(src.getZip64EndOfCentralDirectoryLocator());
        copy.setZip64EndOfCentralDirectoryRecord(src.getZip64EndOfCentralDirectoryRecord());
        copy.setZip64Format(src.isZip64Format());
        copy.setNestedZipFile(src.isNestedZipFile());
        copy.setStart(src.getStart());
        copy.setEnd(src.getEnd());
        copy.setSplitLength(src.getSplitLength());
        return copy;
    }
}
