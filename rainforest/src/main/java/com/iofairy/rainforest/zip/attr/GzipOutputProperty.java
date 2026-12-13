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
import lombok.ToString;
import org.apache.commons.compress.compressors.gzip.ExtraField;
import org.apache.commons.compress.compressors.gzip.GzipParameters;

import java.nio.charset.Charset;
import java.nio.charset.UnsupportedCharsetException;

/**
 * GZIP压缩时的属性设置
 *
 * <p><b>非线程安全提示：</b>本配置实例的字段是可变的，<b>不建议跨线程共享同一个配置实例</b>；若必须共享，请确保在使用期间不修改任何字段（包括嵌套的可变对象）。可通过 {@link #clone()} 复制一份独立配置。</p>
 *
 * @since 0.0.3
 */
@Getter
@ToString
public class GzipOutputProperty implements ArchiveOutputProperty, Cloneable {
    /**
     * 文件名编码1
     */
    private String fileNameEncoding1 = "ISO-8859-1";
    /**
     * 文件名编码2
     */
    private String fileNameEncoding2 = "GBK";

    private GzipParameters gzipParameters = new GzipParameters();

    public GzipOutputProperty() {
    }

    public static GzipOutputProperty of() {
        return new GzipOutputProperty();
    }

    public GzipOutputProperty setFileNameEncoding1(String fileNameEncoding) {
        if (!Charset.isSupported(fileNameEncoding)) throw new UnsupportedCharsetException(fileNameEncoding);

        this.fileNameEncoding1 = fileNameEncoding;
        return this;
    }

    public GzipOutputProperty setFileNameEncoding2(String fileNameEncoding) {
        if (!Charset.isSupported(fileNameEncoding)) throw new UnsupportedCharsetException(fileNameEncoding);

        this.fileNameEncoding2 = fileNameEncoding;
        return this;
    }

    public GzipOutputProperty setGzipParameters(GzipParameters gzipParameters) {
        if (gzipParameters != null) {
            this.gzipParameters = gzipParameters;
        }
        return this;
    }

    /**
     * 逐字段拷贝一份新的 {@link GzipParameters}（深拷贝），克隆副本与源对象互不影响。<br>
     * 其中 {@code extraField}（{@link ExtraField}）无公共拷贝途径，克隆后仍为共享引用
     *
     * @param src 源 GzipParameters
     * @return 拷贝出的新 GzipParameters
     */
    public static GzipParameters copyGzipParameters(GzipParameters src) {
        GzipParameters dest = new GzipParameters();
        dest.setBufferSize(src.getBufferSize());
        dest.setComment(src.getComment());
        dest.setCompressionLevel(src.getCompressionLevel());
        dest.setDeflateStrategy(src.getDeflateStrategy());
        dest.setExtraField(src.getExtraField());
        dest.setFileNameCharset(src.getFileNameCharset());
        dest.setHeaderCRC(src.getHeaderCRC());
        dest.setModificationInstant(src.getModificationInstant());
        dest.setOS(src.getOS());
        dest.setFileName(src.getFileName());
        return dest;
    }

    /**
     * 克隆当前配置对象（深拷贝）。<br>
     * 可变字段 {@code gzipParameters} 通过 {@link #copyGzipParameters(GzipParameters)} 复制为独立对象；<br>
     * 其余不可变字段（String 等）由 {@code super.clone()} 直接拷贝
     *
     * @return 克隆出的新配置对象
     */
    @Override
    public GzipOutputProperty clone() {
        try {
            GzipOutputProperty copy = (GzipOutputProperty) super.clone();
            copy.gzipParameters = copyGzipParameters(this.gzipParameters);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}
