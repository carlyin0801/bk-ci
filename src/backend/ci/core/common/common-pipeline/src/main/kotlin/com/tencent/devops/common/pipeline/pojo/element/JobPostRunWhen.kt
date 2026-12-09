/*
 * Tencent is pleased to support the open source community by making BK-CI 蓝鲸持续集成平台 available.
 *
 * Copyright (C) 2019 Tencent.  All rights reserved.
 *
 * BK-CI 蓝鲸持续集成平台 is licensed under the MIT license.
 *
 * A copy of the MIT License is included in this file.
 *
 *
 * Terms of the MIT License:
 * ---------------------------------------------------
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
 * documentation files (the "Software"), to deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or substantial portions of
 * the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT
 * LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN
 * NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
 * WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE
 * SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

package com.tencent.devops.common.pipeline.pojo.element

/**
 * Job收尾步骤(post-steps)的运行时机，对应YAML的`when`（标量或列表）。
 * [ElementAdditionalOptions.runWhen]为本枚举的多选列表，命中任一即运行；三项全选即「总是运行」。
 *
 * 与主步骤的[RunCondition]是**两套独立的判定**，不要混用：
 * - 主步骤的[RunCondition]判的是「本插件之前的那些主步骤」的成败；
 * - 本枚举判的是「主步骤区全部结束时冻结下来的Job主状态」，不扫前序、也不看同段其它收尾步骤的结果。
 *
 * 因此收尾步骤上的[ElementAdditionalOptions.runCondition]一律被忽略（用户从YAML误写也不生效），
 * 判定入口统一收敛到[com.tencent.devops.process.engine.control.ControlUtils.checkTaskSkip]的收尾分支。
 */
enum class JobPostRunWhen(val yamlValue: String) {
    /** Job成功时 */
    ON_SUCCESS("success"),

    /** Job失败类终态时（含Job/步骤超时）。被「失败时继续」放过的失败不使Job失败，故不触发 */
    ON_FAILURE("failure"),

    /** Job被取消时 */
    ON_CANCEL("cancel");

    companion object {
        /** YAML里「总是运行」的写法，等价于三项全选 */
        const val YAML_ALWAYS = "always"

        /** 全部运行时机，顺序即规范顺序，落库与导出都按它排。未配置时按全选处理（产品规范：默认总是运行） */
        val ALL: List<JobPostRunWhen> = values().toList()

        /** YAML `when`的合法取值，用于报错提示与JSON Schema对齐 */
        val yamlValues: List<String> = listOf(YAML_ALWAYS) + ALL.map { it.yamlValue }

        /**
         * 解析YAML `when`，兼容标量与列表两种写法，返回规范化后的运行时机。
         * 省略或`always`时返回[ALL]；空列表、非字符串元素或不认识的取值返回null由调用方报错。
         */
        fun parseYaml(yamlValue: Any?): List<JobPostRunWhen>? = when (yamlValue) {
            null -> ALL
            is String -> parseYamlScalar(yamlValue)
            is Collection<*> -> {
                val parsed = yamlValue.map { item -> (item as? String)?.takeIf { it.isNotBlank() }?.let(::parseYamlScalar) }
                if (parsed.isEmpty() || parsed.any { it == null }) null else normalize(parsed.filterNotNull().flatten())
            }
            else -> null
        }

        /** [runWhen]导出为YAML `when`：全选省略，单选出标量，多选出列表 */
        fun toYaml(runWhen: Collection<JobPostRunWhen>?): Any? {
            val normalized = resolve(runWhen)
            return when (normalized.size) {
                ALL.size -> null
                1 -> normalized.first().yamlValue
                else -> normalized.map { it.yamlValue }
            }
        }

        /** 实际生效的运行时机：未配置（null或空）按全选处理 */
        fun resolve(runWhen: Collection<JobPostRunWhen>?): List<JobPostRunWhen> =
            if (runWhen.isNullOrEmpty()) ALL else normalize(runWhen)

        /** 去重并按规范顺序排列 */
        fun normalize(runWhen: Collection<JobPostRunWhen>): List<JobPostRunWhen> = ALL.filter { it in runWhen }

        private fun parseYamlScalar(yamlValue: String): List<JobPostRunWhen>? {
            val normalized = yamlValue.trim().lowercase()
            if (normalized.isEmpty() || normalized == YAML_ALWAYS) return ALL
            return ALL.firstOrNull { it.yamlValue == normalized }?.let { listOf(it) }
        }
    }
}

