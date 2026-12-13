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
 * OR EXPRESS OR IMPLIED.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.iofairy.rainforest.zip.attr;

import com.github.junrar.UnrarCallback;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import lombok.experimental.Accessors;

/**
 * RAR解压时的属性设置
 *
 * <p><b>非线程安全提示：</b>本配置实例的字段是可变的，<b>不建议跨线程共享同一个配置实例</b>；若必须共享，请确保在使用期间不修改任何字段（包括嵌套的可变对象）。可通过 {@link #clone()} 复制一份独立配置。</p>
 *
 * @since 0.7.2
 */
@Getter
@ToString
public class RarInputProperty implements ArchiveInputProperty, Cloneable {
    /**
     * 解压时允许的字典大小上限（字节）。<br>
     * RAR5 的解压字典最大可达 64GiB，此上限可防止恶意压缩包在解压时申请超大内存；<br>
     * {@code null} 表示使用 junrar 内置默认值（4GiB 上限）
     */
    @Setter
    @Accessors(chain = true)
    private Long maxDictionarySize;

    /**
     * junrar 的解压回调（{@link UnrarCallback}）。<br>
     * 主要用于<b>解压进度上报</b>：junrar 在读取压缩数据的过程中会触发 {@code volumeProgressChanged(current, total)}，
     * 其中 {@code current/total} 为<b>压缩后</b>的字节数（非解压后大小）；<br>
     * 分卷 RAR 不受支持（见 {@code SuperRar} 说明），因此 {@code isNextVolumeReady} 不会被触发；<br>
     * {@code null} 表示不启用回调（默认）
     */
    @Setter
    @Accessors(chain = true)
    private UnrarCallback unrarCallback;

    public RarInputProperty() {
    }

    public static RarInputProperty of() {
        return new RarInputProperty();
    }

    /**
     * 克隆当前配置对象（深拷贝）。<br>
     * {@code maxDictionarySize} 为不可变类型（Long）；{@code unrarCallback} 为无状态的回调接口实例，
     * 共享同一引用是安全的，浅拷贝即为完全独立的深拷贝
     *
     * @return 克隆出的新配置对象
     */
    @Override
    public RarInputProperty clone() {
        try {
            return (RarInputProperty) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }
}
