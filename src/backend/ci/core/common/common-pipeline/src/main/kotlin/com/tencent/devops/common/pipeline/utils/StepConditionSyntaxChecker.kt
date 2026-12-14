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

package com.tencent.devops.common.pipeline.utils

import com.tencent.devops.common.expression.expression.ExpressionConstants
import com.tencent.devops.common.expression.expression.functions.StatusFunctions

/**
 * 自定义条件表达式的保存期静态检查。
 *
 * 只拦「在运行期 100% 跑不出结果、且失败会被 ControlUtils 静默吞掉」的两类写法：
 *
 * 1. 未知函数名。运行期 `ExpressionParser.createTree` 的 allowUnknownKeywords 为 false，
 *    不在内置表与 [StatusFunctions] 里的函数一律抛 UnrecognizedFunction。
 * 2. `${{ }}` 整体包壳。引擎把 `${{ x }}` 和 `${x}` 当同一种变量占位符处理
 *    （见 EnvUtils 的 tPattern）：壳内文字查不到同名变量就原样留下，表达式随后以
 *    `Unexpected symbol: '${{'` 解析失败。
 *
 * 故意不拦未知上下文前缀（`github.` / `env.`）和未知属性（`.outcome`）——运行期的
 * 上下文根名是由当次构建变量现场喂进去的，保存期无从区分「GitHub 语法」和
 * 「用户自定义的运行期变量」，拦了就是误杀。
 */
object StepConditionSyntaxChecker {

    /**
     * @param origin 用户原样写下的表达式，用于回显，让用户能在表单里找到对应那一行
     * @param suggestion 建议改成的写法。会填进已翻译的 2101396（「请改用：{2}」），因此这里不能带自然语言
     */
    data class Violation(val origin: String, val suggestion: String)

    /**
     * 受支持的函数清单，用于在报错里直接告诉用户可以写什么。
     *
     * 状态函数不在 WELL_KNOWN_FUNCTIONS 里——它们取值依赖调用现场，由 ControlUtils 在每次判定时
     * 作为扩展函数注册（见 [StatusFunctions]），但在保存期它们同样是合法写法，必须一并放行。
     */
    val supportedFunctions: List<String> =
        (ExpressionConstants.WELL_KNOWN_FUNCTIONS.values.map { it.name } + StatusFunctions.names).sorted()

    private val supportedFunctionHint = supportedFunctions.joinToString(" / ")

    private val knownFunctions: Set<String> = supportedFunctions.map { it.lowercase() }.toSet()

    // 与 EnvUtils.tPattern 的双花括号分支保持一致：壳内不允许再出现 $ 和花括号
    private val doubleBracePattern = Regex("""\$\{\{([^${'$'}{}]*)}}""")

    // 纯变量引用，形如 a、a.b.c、a.b[0]。这类 ${{ }} 与 ${} 同义，现网可能真能跑通，不拦
    private val pureVariableRef = Regex("""[A-Za-z_][A-Za-z0-9_.-]*(\[[^\[\]]*])?""")

    // 表达式语言的字符串字面量，单引号内用 '' 转义
    private val stringLiteral = Regex("""'(?:[^']|'')*'""")

    // 标识符紧跟左括号即函数调用；分组用的括号前面不会是标识符
    private val functionCall = Regex("""([A-Za-z_][A-Za-z0-9_]*)\s*\(""")

    /**
     * @return 命中则返回待报错的 [Violation]，合规或无法判定时返回 null
     */
    fun check(expression: String?): Violation? {
        val origin = expression?.trim()
        if (origin.isNullOrEmpty()) {
            return null
        }

        val unwrapped = stripExpressionWrappers(origin)
        firstUnknownFunction(unwrapped)?.let {
            return Violation(origin, supportedFunctionHint)
        }
        firstStatusFunctionWithArguments(unwrapped)?.let {
            return Violation(origin, "$it()")
        }

        // 去壳后没有别的毛病，那问题就只是这层壳，直接把裸写法给出来
        return if (unwrapped != origin) Violation(origin, unwrapped) else null
    }

    /**
     * 剥掉包住表达式的 `${{ }}`，但放过壳内是纯变量引用的形态。
     */
    private fun stripExpressionWrappers(expression: String) =
        doubleBracePattern.replace(expression) { match ->
            val inner = match.groupValues[1].trim()
            if (inner.isEmpty() || pureVariableRef.matches(inner)) match.value else inner
        }

    private fun firstUnknownFunction(expression: String): String? {
        val withoutLiterals = stringLiteral.replace(expression, "''")
        return functionCall.findAll(withoutLiterals)
            .map { it.groupValues[1] }
            .firstOrNull { it.lowercase() !in knownFunctions }
    }

    /**
     * 状态函数登记的参数个数是 0，运行期带参调用会解析失败，步骤被静默跳过。
     */
    private fun firstStatusFunctionWithArguments(expression: String): String? {
        val withoutLiterals = stringLiteral.replace(expression, "''")
        return functionCall.findAll(withoutLiterals)
            .firstOrNull { match ->
                match.groupValues[1].lowercase() in StatusFunctions.names &&
                    withoutLiterals.substring(match.range.last + 1).trimStart().firstOrNull() != ')'
            }
            ?.groupValues?.get(1)
    }
}
