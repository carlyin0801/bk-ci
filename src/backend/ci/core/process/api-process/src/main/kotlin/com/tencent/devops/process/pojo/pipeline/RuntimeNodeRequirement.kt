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

package com.tencent.devops.process.pojo.pipeline

import com.tencent.devops.common.pipeline.pojo.setting.RuntimeNodeStatus
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResourceType
import io.swagger.v3.oas.annotations.media.Schema

@Schema(title = "流水线启动时是否需要指定运行节点")
data class RuntimeNodeRequirement(
    @get:Schema(title = "判定所依据的版本号", required = true)
    val version: Int,
    @get:Schema(title = "流水线设置上的运行资源类型，未填写时为空", required = false)
    val resourceType: RuntimeResourceType?,
    @get:Schema(title = "流水线设置上的运行资源标识", required = false)
    val resourceId: String?,
    @get:Schema(title = "流水线设置上的运行资源名称（环境名）", required = false)
    val resourceName: String?,
    @get:Schema(title = "判定结果", required = true)
    val status: RuntimeNodeStatus,
    @get:Schema(title = "启动时是否必须指定运行节点（定时为启动范围）", required = true)
    val nodeRequired: Boolean,
    @get:Schema(title = "将要运行、且使用流水线运行资源的 Job 名称", required = true)
    val jobsUsingPipelineResource: List<String>
)
