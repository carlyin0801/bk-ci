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

package com.tencent.devops.process.service.callchain

import com.tencent.devops.process.engine.pojo.BuildInfo
import com.tencent.devops.process.engine.pojo.PipelineBuildTask
import com.tencent.devops.process.pojo.pipeline.callchain.RelatedBuildSourceType

/**
 * 「关联构建」边解析器。
 *
 * 本期仅注册 [SubPipelineCallRelationResolver]；后续制品到达 / 同 commit 等来源
 * 各自实现本接口并声明 [sourceType]，由装配层按来源挑选，无需改树形装配与失败源判定。
 */
interface RelatedBuildRelationResolver {

    val sourceType: RelatedBuildSourceType

    /**
     * 解析当前构建的直接父锚点；无父则返回 null。
     */
    fun resolveParentAnchor(
        projectId: String,
        pipelineId: String,
        buildId: String
    ): RelatedBuildParentAnchor?

    /**
     * 列出当前构建触发出的直接子边（同父多步骤各自一条，不串链）。
     *
     * @param preloadedTasks 若调用方已加载过该构建任务列表，传入以避免重复查库
     * @param buildInfoCache 跨节点复用的 BuildInfo 缓存，key=`projectId:buildId`
     */
    fun listChildEdges(
        projectId: String,
        pipelineId: String,
        buildId: String,
        buildNum: Int?,
        preloadedTasks: Collection<PipelineBuildTask>? = null,
        buildInfoCache: MutableMap<String, BuildInfo?>? = null
    ): List<RelatedBuildEdge>
}
