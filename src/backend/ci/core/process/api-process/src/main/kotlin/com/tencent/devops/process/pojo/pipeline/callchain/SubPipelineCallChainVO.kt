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
 * 子流水线调用链整包响应，供侧栏树、面包屑、失败源与运行中索引使用。
 *
 * [hasCallChain]=false 时前端不展示侧栏；其余字段可为空。
 */
@Schema(title = "子流水线调用链")
data class SubPipelineCallChainVO(
    @get:Schema(title = "是否存在调用链关系；无则前端不展示侧栏", required = true)
    val hasCallChain: Boolean,
    @get:Schema(title = "关联来源类型（上位名「关联构建」下的副标）", required = true)
    val sourceType: RelatedBuildSourceType = RelatedBuildSourceType.SUB_PIPELINE_CALL,
    @get:Schema(title = "来源副标文案，前端可直接展示", required = true)
    val sourceLabel: String = "子流水线调用",
    @get:Schema(title = "链根节点；hasCallChain=false 时为空", required = false)
    val root: CallChainNodeVO? = null,
    @get:Schema(title = "链根节点键", required = false)
    val rootNodeKey: String? = null,
    @get:Schema(title = "当前 focus 节点键", required = false)
    val currentNodeKey: String? = null,
    @get:Schema(title = "从根到当前的面包屑祖先路径（含当前）", required = true)
    val breadcrumbs: List<CallChainBreadcrumbVO> = emptyList(),
    @get:Schema(title = "失败源列表（按树前序），供 i/n 工具条", required = true)
    val failureSources: List<CallChainNodeRefVO> = emptyList(),
    @get:Schema(title = "运行中叶子列表（按树前序），供运行中工具条", required = true)
    val runningLeaves: List<CallChainNodeRefVO> = emptyList(),
    @get:Schema(title = "实际纳入的节点数", required = true)
    val nodeCount: Int = 0,
    @get:Schema(title = "是否因深度/节点上限被截断", required = true)
    val truncated: Boolean = false,
    @get:Schema(title = "截断提示", required = false)
    val truncateHint: String? = null
)
