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

package com.tencent.devops.process.engine.service

import com.tencent.devops.common.pipeline.enums.ChannelCode
import com.tencent.devops.common.pipeline.pojo.BuildParameters
import com.tencent.devops.common.pipeline.utils.JobRuntimeResourceUtils
import com.tencent.devops.process.utils.NODE_AGENT_ID

/**
 * 流水线启动权限扩展校验
 *
 * 用于在流水线启动前，基于启动参数与启动人做额外的权限校验。
 */
interface PipelineStartupPermissionExtService {

    /**
     * 这次构建要用到的全部节点：流程级的 [NODE_AGENT_ID]，加上创作任务自己指定资源时
     * 记在 [JobRuntimeResourceUtils.JOB_RUNTIME_NODES] 里的节点。重新执行、重放沿用的原节点也在其中。
     * 校验节点权限时应逐个校验，只看 [NODE_AGENT_ID] 会漏掉创作任务自己指定的节点。
     */
    fun startupAgentHashIds(pipelineParamMap: Map<String, BuildParameters>): Set<String> {
        val pipelineAgent = pipelineParamMap[NODE_AGENT_ID]?.value?.toString()?.takeIf { it.isNotBlank() }
        val jobAgents = JobRuntimeResourceUtils.parseJobRuntimeNodes(
            pipelineParamMap[JobRuntimeResourceUtils.JOB_RUNTIME_NODES]?.value?.toString()
        ).values.map { it.agentHashId }
        return (listOfNotNull(pipelineAgent) + jobAgents).toSet()
    }

    /**
     * 校验启动人对本次启动的操作权限，校验不通过时应抛出异常以阻断启动。
     *
     * @param userId 启动人
     * @param projectId 项目ID
     * @param pipelineId 流水线ID
     * @param pipelineParamMap 解析后的流水线启动参数
     */
    fun checkStartupPermission(
        userId: String,
        projectId: String,
        pipelineId: String,
        pipelineParamMap: Map<String, BuildParameters>,
        channelCode: ChannelCode
    )
}
