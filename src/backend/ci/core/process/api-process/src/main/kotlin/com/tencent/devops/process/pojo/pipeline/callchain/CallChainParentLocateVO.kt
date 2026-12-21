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

package com.tencent.devops.process.pojo.pipeline.callchain

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 回到直接父构建画布并高亮对应「子流水线调用」步骤所需的定位信息。
 * 位码所属画布是直接父构建，不是一律指向链根。
 */
@Schema(title = "父内定位信息")
data class CallChainParentLocateVO(
    @get:Schema(title = "父构建所属项目ID", required = true)
    val projectId: String,
    @get:Schema(title = "父流水线ID", required = true)
    val pipelineId: String,
    @get:Schema(title = "父构建ID", required = true)
    val buildId: String,
    @get:Schema(title = "父构建号", required = false)
    val buildNum: Int? = null,
    @get:Schema(title = "父构建中调用步骤的 stageId", required = false)
    val stageId: String? = null,
    @get:Schema(title = "父构建中调用步骤的 containerId", required = false)
    val containerId: String? = null,
    @get:Schema(title = "父构建中调用步骤的 taskId", required = false)
    val taskId: String? = null,
    @get:Schema(title = "父调用步骤名称", required = false)
    val taskName: String? = null,
    @get:Schema(title = "父调用步骤执行次数", required = false)
    val executeCount: Int? = null,
    @get:Schema(title = "位码（如 2-1，stage-job 1-based；前端亦可自行按 model 重算）", required = false)
    val positionCode: String? = null
)
