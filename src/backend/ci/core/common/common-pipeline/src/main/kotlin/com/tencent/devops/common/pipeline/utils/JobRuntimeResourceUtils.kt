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

import com.fasterxml.jackson.core.type.TypeReference
import com.tencent.devops.common.api.util.JsonUtil
import com.tencent.devops.common.pipeline.Model
import com.tencent.devops.common.pipeline.container.VMBuildContainer
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeNodeStatus
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResource
import com.tencent.devops.common.pipeline.type.agent.CreateAgentIdDispatchType

/**
 * Job 级运行资源判定。只看派发类型为 [CreateAgentIdDispatchType] 的 Job：
 * 它们默认使用流水线设置上的运行资源，也可以在 Job 上自己指定。其他派发类型自己声明执行机器，不参与判定。
 *
 * 只数勾选了「启用本 Job」的 Job：运行条件还要等前序结果的、执行预览里取消了插件的都要数，
 * 未启用的不数，它保存的运行资源原样留着。
 */
object JobRuntimeResourceUtils {

    /**
     * 每个自己指定了运行资源的 Job 这一次实际使用的节点，值为 JSON：
     * `{"<containerHashId>": {"agentHashId": "...", "envHashId": "..."}}`。
     * 启动时写入，派发时读取；重新执行沿用其中的节点，不重新从环境里取。
     */
    const val JOB_RUNTIME_NODES = "BK_CI_JOB_RUNTIME_NODES"

    private val VARIABLE_REF_REGEX = Regex("^\\$\\{\\{\\s*[A-Za-z_][\\w.\\-]*\\s*}}$")

    /** 值里带变量占位，启动时才能确定 */
    fun isVariable(value: String?): Boolean = value?.contains("\${{") == true

    /** 整个值恰好是一条变量引用 */
    fun isValidVariableRef(value: String?): Boolean = value != null && VARIABLE_REF_REGEX.matches(value.trim())

    /** 可以按运行资源派发的 Job，不论是否启用 */
    fun resourceJobs(model: Model): List<VMBuildContainer> = model.stages.drop(1).flatMap { stage ->
        stage.containers.filterIsInstance<VMBuildContainer>().filter { it.dispatchType is CreateAgentIdDispatchType }
    }

    /** 将要运行、且没有自己指定运行资源的 Job，它们使用流水线设置上的运行资源 */
    fun jobsUsingPipelineResource(model: Model): List<VMBuildContainer> =
        resourceJobs(model).filter { it.containerEnabled() && it.ownResource() == null }

    /** 将要运行、且自己指定了运行资源的 Job */
    fun jobsWithOwnResource(model: Model): List<VMBuildContainer> =
        resourceJobs(model).filter { it.containerEnabled() && it.ownResource() != null }

    /** 是否仍有将要运行的 Job 使用流水线设置上的运行资源 */
    fun needPipelineResource(model: Model): Boolean =
        resourceJobs(model).any { it.containerEnabled() && it.ownResource() == null }

    /**
     * 仍要使用流水线设置上运行资源的 Job 名称，只给错误提示用。
     * 名称为空时依次用 jobId、容器 id。过多时只列出前面几个。
     */
    fun missingRuntimeResourceJobNames(model: Model, limit: Int = 8): String {
        val names = jobsUsingPipelineResource(model).map { job ->
            job.name.takeIf { it.isNotBlank() }
                ?: job.jobId?.takeIf { it.isNotBlank() }
                ?: job.id?.takeIf { it.isNotBlank() }
                ?: "-"
        }
        if (names.isEmpty()) return "-"
        val shown = names.take(limit).joinToString(", ")
        return if (names.size > limit) "$shown..." else shown
    }

    /**
     * 启动时要不要指定运行节点。手动执行、定时启动范围、子流水线调用、发布用同一个判定。
     * [resource] 为流水线设置上的运行资源，未填写时为空。
     */
    fun runtimeNodeStatus(model: Model, resource: RuntimeResource?): RuntimeNodeStatus {
        val enabled = resourceJobs(model).filter { it.containerEnabled() }
        return when {
            enabled.isEmpty() -> RuntimeNodeStatus.NO_RESOURCE_JOB
            enabled.all { it.ownResource() != null } -> RuntimeNodeStatus.ALL_JOBS_SPECIFIED
            resource == null -> RuntimeNodeStatus.RESOURCE_MISSING
            resource.group -> RuntimeNodeStatus.RESOURCE_ENV_NEED_NODE
            else -> RuntimeNodeStatus.RESOURCE_SINGLE
        }
    }

    /**
     * 运行资源填写不完整的 Job：选了类型没选对象，或写了内容却不是一条变量引用。
     * 未启用的 Job 也要检查，重新勾选后不能带着坏数据运行。
     */
    fun invalidJobResources(model: Model): List<Pair<VMBuildContainer, InvalidReason>> =
        resourceJobs(model).mapNotNull { job ->
            val dispatch = job.dispatchType as CreateAgentIdDispatchType
            if (dispatch.runtimeResourceType == null) return@mapNotNull null
            val id = dispatch.runtimeResourceId
            when {
                id.isNullOrBlank() -> job to InvalidReason.EMPTY
                isVariable(id) && !isValidVariableRef(id) -> job to InvalidReason.BAD_VARIABLE
                else -> null
            }
        }

    /** 一个 Job 在 [JOB_RUNTIME_NODES] 里的键 */
    fun jobKey(job: VMBuildContainer): String? =
        job.containerHashId?.takeIf { it.isNotBlank() } ?: job.jobId?.takeIf { it.isNotBlank() }

    fun parseJobRuntimeNodes(raw: String?): Map<String, JobRuntimeNode> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            JsonUtil.to(raw, object : TypeReference<Map<String, JobRuntimeNode>>() {})
                .filterValues { it.agentHashId.isNotBlank() }
        } catch (ignored: Exception) {
            emptyMap()
        }
    }

    fun toJson(nodes: Map<String, JobRuntimeNode>): String = JsonUtil.toJson(nodes, formatted = false)

    private fun VMBuildContainer.ownResource() = (dispatchType as? CreateAgentIdDispatchType)?.jobRuntimeResource()

    enum class InvalidReason {
        /** 选了类型没选对象 */
        EMPTY,

        /** 写了内容但不是一条变量引用 */
        BAD_VARIABLE
    }

    /** 一个 Job 这一次使用的节点；[envHashId] 为空表示指定的是单台机器 */
    data class JobRuntimeNode(
        val agentHashId: String = "",
        val envHashId: String? = null
    )
}
