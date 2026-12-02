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

package com.tencent.devops.process.engine.atom.parser

import com.tencent.devops.common.api.exception.ErrorCodeException
import com.tencent.devops.common.pipeline.container.VMBuildContainer
import com.tencent.devops.common.pipeline.utils.JobRuntimeResourceUtils
import com.tencent.devops.process.constant.ProcessMessageCode
import com.tencent.devops.process.engine.service.PipelineContainerService
import org.slf4j.LoggerFactory
import com.tencent.devops.common.pipeline.type.DispatchType
import com.tencent.devops.common.pipeline.type.agent.AgentDispatchType
import com.tencent.devops.common.pipeline.type.agent.CreateAgentIdDispatchType
import com.tencent.devops.common.pipeline.type.agent.ThirdPartyAgentEnvDispatchType
import com.tencent.devops.common.pipeline.type.agent.ThirdPartyAgentIDDispatchType
import com.tencent.devops.common.pipeline.type.docker.DockerDispatchType
import com.tencent.devops.process.engine.pojo.PipelineBuildTask
import com.tencent.devops.process.service.BuildVariableService
import com.tencent.devops.process.utils.NODE_ENV_HASH_ID
import com.tencent.devops.process.utils.NODE_WORKSPACE
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

@Component
class DispatchTypeBuilder @Autowired constructor(
    private val dispatchTypeParser: DispatchTypeParser,
    private val buildVariableService: BuildVariableService,
    private val pipelineContainerService: PipelineContainerService
) {
    /**
     * @param requireJobNode Job 自己指定了运行资源却找不到启动时记录的节点时是否报错。
     * 只在申请构建机时要求；关机、强制终止时仍要能组装出派发信息去回收
     */
    fun getDispatchType(
        task: PipelineBuildTask,
        param: VMBuildContainer,
        requireJobNode: Boolean = false
    ): DispatchType {
        val dispatchType: DispatchType
        /**
         * 新版的构建环境直接传入指定的构建机方式
         */
        if (param.dispatchType != null) {
            dispatchType = param.dispatchType!!
        } else {
            // 第三方构建机ID
            val agentId = param.thirdPartyAgentId ?: ""
            // 构建环境ID
            val envId = param.thirdPartyAgentEnvId ?: ""
            val workspace = param.thirdPartyWorkspace ?: ""
            dispatchType = if (agentId.isNotBlank()) {
                ThirdPartyAgentIDDispatchType(
                    displayName = agentId,
                    workspace = workspace,
                    agentType = AgentDispatchType.ID,
                    dockerInfo = null,
                    reusedInfo = null
                )
            } else if (envId.isNotBlank()) {
                ThirdPartyAgentEnvDispatchType(
                    envName = envId,
                    envProjectId = null,
                    workspace = workspace,
                    agentType = AgentDispatchType.ID,
                    dockerInfo = null,
                    reusedInfo = null
                )
            } // docker建机指定版本(旧)
            else if (!param.dockerBuildVersion.isNullOrBlank()) {
                DockerDispatchType(param.dockerBuildVersion!!)
            } else {
                DockerDispatchType(param.dockerBuildVersion!!)
            }
        }

        // 处理dispatchType中的BKSTORE镜像信息
        dispatchTypeParser.parse(
            userId = task.starter, projectId = task.projectId,
            pipelineId = task.pipelineId, buildId = task.buildId, dispatchType = dispatchType
        )

        val variables = buildVariableService.getAllVariable(
            projectId = task.projectId,
            pipelineId = task.pipelineId,
            buildId = task.buildId
        )
        dispatchType.replaceVariable(variables)
        if (dispatchType is CreateAgentIdDispatchType && dispatchType.hasJobRuntimeResource()) {
            // Job 自己指定了运行资源：使用启动时为它确定的节点，不用设置上的节点和工作空间。
            // 工作空间未填写时为空，即这一次执行节点上的默认目录
            val node = findJobRuntimeNode(task, param, variables)
            if (node == null) {
                if (requireJobNode) {
                    throw ErrorCodeException(
                        errorCode = ProcessMessageCode.ERROR_JOB_RUNTIME_RESOURCE_UNRESOLVED,
                        params = arrayOf(param.name)
                    )
                }
                logger.warn("[${task.buildId}]|${task.containerId}|job runtime node not found")
            } else {
                dispatchType.value = node.agentHashId
                dispatchType.envHashId = node.envHashId?.takeIf { it.isNotBlank() }
            }
            dispatchType.workspace = dispatchType.workspace?.takeIf { it.isNotBlank() }
        } else if (dispatchType is CreateAgentIdDispatchType) {
            // 工作空间两级优先级：Job 级未指定时回落到运行资源级，仍为空则使用 Agent 默认工作空间
            if (dispatchType.workspace.isNullOrBlank()) {
                dispatchType.workspace = variables[NODE_WORKSPACE]?.takeIf { it.isNotBlank() }
            }
            // 运行资源是单台数字分身/云桌面时没有所属环境，此处必须置空：
            // 否则默认值里的变量占位符无从替换，会被下游当成环境 hashId 解码出一个错误的环境
            dispatchType.envHashId = variables[NODE_ENV_HASH_ID]?.takeIf { it.isNotBlank() }
        }
        return dispatchType
    }

    /**
     * 启动时按编排里的 Job 记录节点。矩阵分裂出的子 Job 是新生成的容器，
     * 按所属矩阵组的容器取记录，整组使用同一个节点。
     */
    private fun findJobRuntimeNode(
        task: PipelineBuildTask,
        param: VMBuildContainer,
        variables: Map<String, String>
    ): JobRuntimeResourceUtils.JobRuntimeNode? {
        val nodes = JobRuntimeResourceUtils.parseJobRuntimeNodes(variables[JobRuntimeResourceUtils.JOB_RUNTIME_NODES])
        if (nodes.isEmpty()) return null
        val groupId = param.matrixGroupId?.takeIf { it.isNotBlank() }
            ?: return JobRuntimeResourceUtils.jobKey(param)?.let { nodes[it] }
        val group = pipelineContainerService.getContainer(
            projectId = task.projectId,
            buildId = task.buildId,
            stageId = task.stageId,
            containerId = groupId
        ) ?: return null
        return listOfNotNull(group.containerHashId, group.jobId)
            .firstNotNullOfOrNull { key -> key.takeIf { it.isNotBlank() }?.let { nodes[it] } }
    }

    companion object {
        private val logger = LoggerFactory.getLogger(DispatchTypeBuilder::class.java)
    }
}
