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

/**
 * 归档文件属性
 *
 * <p><b>非线程安全提示：</b>各配置实现类的字段是可变的，<b>不建议跨线程共享同一个配置实例</b>；若必须共享，请确保在使用期间不修改任何字段（包括嵌套的可变对象）。各实现类均提供 {@code clone()} 方法（深拷贝：可变字段复制为独立对象，个别无拷贝途径的字段除外，详见各类 clone 的 javadoc），可复制一份独立配置。</p>
 *
 * @since 0.0.3
 */
public interface ArchiveProperty {
}
