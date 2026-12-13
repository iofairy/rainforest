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

import java.nio.charset.Charset;
import java.nio.charset.UnsupportedCharsetException;

/**
 * 7zip解压时的属性设置
 *
 * <p><b>非线程安全提示：</b>本配置实例的字段是可变的，<b>不建议跨线程共享同一个配置实例</b>；若必须共享，请确保在使用期间不修改任何字段（包括嵌套的可变对象）。可通过 {@link #clone()} 复制一份独立配置。</p>
 *
 * @since 0.2.0
 */
@Getter
@ToString
public class SevenZipInputProperty implements ArchiveInputProperty, Cloneable {
    /**
     * 文件名编码
     */
    private String fileNameEncoding = "GBK";
    /**
     * 未知条目是否使用默认名称代替。<br>
     * {@code null} 表示使用 {@link org.apache.commons.compress.archivers.sevenz.SevenZFile.Builder} 的默认值
     *
     * @since 0.7.2
     */
    private Boolean useDefaultNameForUnnamedEntries;
    /**
     * 是否尝试恢复损坏的压缩包。<br>
     * {@code null} 表示使用 {@link org.apache.commons.compress.archivers.sevenz.SevenZFile.Builder} 的默认值
     *
     * @since 0.7.2
     */
    private Boolean tryToRecoverBrokenArchives;
    /**
     * 未命名条目的默认名称。<br>
     * {@code null} 表示使用 {@link org.apache.commons.compress.archivers.sevenz.SevenZFile.Builder} 的默认值
     *
     * @since 0.7.2
     */
    private String defaultName;
    /**
     * 解压时的最大内存限制（KiB，1 KiB = 1024 字节）。<br>
     * {@code null} 表示使用 {@link org.apache.commons.compress.archivers.sevenz.SevenZFile.Builder} 的默认值（不限制）。
     * 注意：commons-compress 的 {@code setMaxMemoryLimitKb(int)}（不带 i）会额外除以 1024，两者语义不同，本库采用语义明确的 KiB 版本
     *
     * @since 0.7.2
     */
    private Integer maxMemoryLimitKiB;

    public SevenZipInputProperty() {
    }

    public static SevenZipInputProperty of() {
        return new SevenZipInputProperty();
    }

    public SevenZipInputProperty setFileNameEncoding(String fileNameEncoding) {
        if (!Charset.isSupported(fileNameEncoding)) throw new UnsupportedCharsetException(fileNameEncoding);

        this.fileNameEncoding = fileNameEncoding;
        return this;
    }

    public SevenZipInputProperty setUseDefaultNameForUnnamedEntries(Boolean useDefaultNameForUnnamedEntries) {
        this.useDefaultNameForUnnamedEntries = useDefaultNameForUnnamedEntries;
        return this;
    }

    public SevenZipInputProperty setTryToRecoverBrokenArchives(Boolean tryToRecoverBrokenArchives) {
        this.tryToRecoverBrokenArchives = tryToRecoverBrokenArchives;
        return this;
    }

    public SevenZipInputProperty setDefaultName(String defaultName) {
        this.defaultName = defaultName;
        return this;
    }

    public SevenZipInputProperty setMaxMemoryLimitKiB(Integer maxMemoryLimitKiB) {
        this.maxMemoryLimitKiB = maxMemoryLimitKiB;
        return this;
    }


    /**
     * 克隆当前配置对象（深拷贝）。<br>
     * 所有字段均为不可变类型（String、Boolean、Integer），浅拷贝即为完全独立的深拷贝
     *
     * @return 克隆出的新配置对象
     */
    @Override
    public SevenZipInputProperty clone() {
        try {
            return (SevenZipInputProperty) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}
