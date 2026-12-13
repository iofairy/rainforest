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
import org.tukaani.xz.ArrayCache;
import org.tukaani.xz.DeltaOptions;
import org.tukaani.xz.FilterOptions;
import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.XZ;

import java.nio.charset.Charset;
import java.nio.charset.UnsupportedCharsetException;

/**
 * xz压缩时的属性设置
 *
 * <p><b>非线程安全提示：</b>本配置实例的字段是可变的，<b>不建议跨线程共享同一个配置实例</b>；若必须共享，请确保在使用期间不修改任何字段（包括嵌套的可变对象）。可通过 {@link #clone()} 复制一份独立配置。</p>
 *
 * @since 0.2.0
 */
@Getter
@ToString
public class XzOutputProperty implements ArchiveInputProperty, Cloneable {
    /**
     * 文件名编码
     */
    private String fileNameEncoding = "GBK";
    /**
     * 预设0-3是快速预设与中等压缩。预设4-6是相当慢的预设与高压缩。默认值为 6。<br>
     * 预设7-9类似于预设6，但使用更大的字典，并有更高的压缩器和解压缩器内存要求。<br>
     * 除非未压缩的文件大小超过8mib、16mib或32mib，否则分别使用预置的7、8或9会浪费内存。
     */
    @Setter
    @Accessors(chain = true)
    private int preset = LZMA2Options.PRESET_DEFAULT;
    /**
     * 过滤操作。这个值不为空时，将使用该值作为压缩级别，而忽略 {@link #preset} 的值
     */
    @Setter
    @Accessors(chain = true)
    FilterOptions[] filterOptions;
    /**
     * Type of the integrity check, for example {@link XZ#CHECK_CRC64}
     */
    @Setter
    @Accessors(chain = true)
    int checkType = XZ.CHECK_CRC64;
    /**
     * Cache to be used for allocating large arrays
     */
    @Setter
    @Accessors(chain = true)
    ArrayCache arrayCache = ArrayCache.getDefaultCache();

    public XzOutputProperty() {
    }

    public static XzOutputProperty of() {
        return new XzOutputProperty();
    }

    public XzOutputProperty setFileNameEncoding(String fileNameEncoding) {
        if (!Charset.isSupported(fileNameEncoding)) throw new UnsupportedCharsetException(fileNameEncoding);

        this.fileNameEncoding = fileNameEncoding;
        return this;
    }


    /**
     * 克隆当前配置对象（深拷贝）。<br>
     * 可变字段 {@code filterOptions} 逐元素复制（{@link LZMA2Options}、{@link DeltaOptions} 通过其公共 {@code clone()} 深拷贝，
     * 其余 FilterOptions 子类无公共拷贝途径，仍为共享引用）；<br>
     * {@code arrayCache} 为缓冲池对象，本身即设计为共享使用，克隆后仍为共享引用；<br>
     * 其余不可变字段由 {@code super.clone()} 直接拷贝
     *
     * @return 克隆出的新配置对象
     */
    @Override
    public XzOutputProperty clone() {
        try {
            XzOutputProperty copy = (XzOutputProperty) super.clone();
            copy.filterOptions = copyFilterOptions(this.filterOptions);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    private static FilterOptions[] copyFilterOptions(FilterOptions[] src) {
        if (src == null) return null;

        FilterOptions[] copy = new FilterOptions[src.length];
        for (int i = 0; i < src.length; i++) {
            FilterOptions fo = src[i];
            if (fo instanceof LZMA2Options) {
                copy[i] = (FilterOptions) ((LZMA2Options) fo).clone();
            } else if (fo instanceof DeltaOptions) {
                copy[i] = (FilterOptions) ((DeltaOptions) fo).clone();
            } else {
                copy[i] = fo;
            }
        }
        return copy;
    }
}
