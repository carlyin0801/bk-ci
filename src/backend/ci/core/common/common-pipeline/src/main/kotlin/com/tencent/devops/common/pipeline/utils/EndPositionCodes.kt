/*
 * Tencent is pleased to support the open source community by making BK-CI 蓝鲸持续集成平台 available.
 *
 * Copyright (C) 2019 Tencent.  All rights reserved.
 *
 * BK-CI 蓝鲸持续集成平台 is licensed under the MIT license.
 *
 * A copy of the MIT License is included in this file.
 *
 * Terms of the MIT License:
 * ---------------------------------------------------
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
 * documentation files (the Software), to deal in the Software without restriction, including without limitation the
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

/**
 * 终态卡片位置编码。
 *
 * 普通 Job：`{stage}-{job}` / `{stage}-{job}-{task}`
 * 矩阵子 Job：在父 Job 序号后追加 `. {matrixOrdinal}`，避免同组子 Job 位置撞车。
 * 前端定位日志用 stageId/containerId/matrixFlag/taskId，不依赖本编码。
 */
object EndPositionCodes {

    fun job(stageIndex: Int, containerSeq: Int, matrixOrdinal: Int? = null): String {
        return if (matrixOrdinal != null && matrixOrdinal > 0) {
            "$stageIndex-$containerSeq.$matrixOrdinal"
        } else {
            "$stageIndex-$containerSeq"
        }
    }

    fun plugin(
        stageIndex: Int,
        containerSeq: Int,
        taskSeq: Int,
        matrixOrdinal: Int? = null
    ): String = "${job(stageIndex, containerSeq, matrixOrdinal)}-$taskSeq"
}
