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

import com.tencent.devops.common.pipeline.pojo.element.SubPipelineCallElement
import com.tencent.devops.process.engine.pojo.BuildInfo
import com.tencent.devops.process.engine.pojo.PipelineBuildTask
import com.tencent.devops.process.engine.service.PipelineRuntimeService
import com.tencent.devops.process.engine.service.PipelineTaskService
import com.tencent.devops.process.engine.service.SubPipelineTaskService
import com.tencent.devops.process.engine.service.record.TaskBuildRecordService
import com.tencent.devops.process.pojo.pipeline.callchain.RelatedBuildSourceType
import com.tencent.devops.process.utils.PIPELINE_START_PARENT_BUILD_ID
import com.tencent.devops.process.utils.PIPELINE_START_PARENT_BUILD_TASK_ID
import com.tencent.devops.process.utils.PIPELINE_START_PARENT_PIPELINE_ID
import com.tencent.devops.process.utils.PIPELINE_START_PARENT_PROJECT_ID
import com.tencent.devops.process.utils.PIPELINE_START_SUB_RUN_MODE
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * 子流水线调用关系解析：复用现网 PARENT_BUILD_ID / SUB_BUILD_ID / subPipelineBuildInfo，
 * 不改写历史数据模型，只读组装调用边。
 *
 * 边的权威优先级：
 * 1. 父任务 [PipelineBuildTask.subBuildId]（当前绑定的子构建）
 * 2. 子构建 BuildInfo（pipelineId / buildNum）；子已清理时回落 record.subPipelineBuildInfo
 * 3. 异步优先读父任务参数；参数缺省时再读子变量 BK_CI_SUB_PIPELINE_RUN_MODE
 */
@Component
class SubPipelineCallRelationResolver @Autowired constructor(
    private val pipelineRuntimeService: PipelineRuntimeService,
    private val pipelineTaskService: PipelineTaskService,
    private val taskBuildRecordService: TaskBuildRecordService,
    private val subPipelineTaskService: SubPipelineTaskService
) : RelatedBuildRelationResolver {

    override val sourceType: RelatedBuildSourceType = RelatedBuildSourceType.SUB_PIPELINE_CALL

    override fun resolveParentAnchor(
        projectId: String,
        pipelineId: String,
        buildId: String
    ): RelatedBuildParentAnchor? {
        val buildInfo = pipelineRuntimeService.getBuildInfo(projectId, buildId) ?: return null
        val parentBuildId = buildInfo.parentBuildId?.takeIf { it.isNotBlank() } ?: return null
        val vars = pipelineRuntimeService.getBuildVariableService(
            projectId = projectId,
            pipelineId = pipelineId,
            buildId = buildId,
            keys = PARENT_ANCHOR_KEYS
        )
        val parentProjectId = vars[PIPELINE_START_PARENT_PROJECT_ID]?.takeIf { it.isNotBlank() } ?: projectId
        val parentPipelineId = vars[PIPELINE_START_PARENT_PIPELINE_ID]?.takeIf { it.isNotBlank() }
            ?: pipelineRuntimeService.getBuildInfo(parentProjectId, parentBuildId)?.pipelineId
            ?: return null
        val varParentBuildId = vars[PIPELINE_START_PARENT_BUILD_ID]
        if (!varParentBuildId.isNullOrBlank() && varParentBuildId != parentBuildId) {
            logger.warn(
                "CALL_CHAIN|parentBuildId mismatch|build=$projectId/$buildId|" +
                    "db=$parentBuildId|var=$varParentBuildId"
            )
        }
        val parentTaskId = buildInfo.parentTaskId?.takeIf { it.isNotBlank() }
            ?: vars[PIPELINE_START_PARENT_BUILD_TASK_ID]?.takeIf { it.isNotBlank() }
        return RelatedBuildParentAnchor(
            parentProjectId = parentProjectId,
            parentPipelineId = parentPipelineId,
            parentBuildId = parentBuildId,
            parentTaskId = parentTaskId
        )
    }

    override fun listChildEdges(
        projectId: String,
        pipelineId: String,
        buildId: String,
        buildNum: Int?,
        preloadedTasks: Collection<PipelineBuildTask>?,
        buildInfoCache: MutableMap<String, BuildInfo?>?
    ): List<RelatedBuildEdge> {
        val tasks = preloadedTasks ?: pipelineTaskService.listByBuildId(projectId, buildId)
        if (tasks.isEmpty()) return emptyList()
        val positionCodeMap = computePositionCodes(tasks)
        val edges = mutableListOf<RelatedBuildEdge>()
        tasks.forEach { task ->
            if (!isSubPipelineCallTask(task)) return@forEach
            val subBuildId = task.subBuildId?.takeIf { it.isNotBlank() } ?: return@forEach
            val subProjectId = task.subProjectId?.takeIf { it.isNotBlank() } ?: projectId
            // 热路径：优先子 BuildInfo（可复用装配层缓存）；仅子已清理时才打 record
            val childBuild = loadBuildInfo(subProjectId, subBuildId, buildInfoCache)
            val enrich = if (childBuild == null) enrichFromRecord(task) else null
            val childPipelineId = childBuild?.pipelineId?.takeIf { it.isNotBlank() }
                ?: enrich?.pipelineId?.takeIf { it.isNotBlank() }
                ?: return@forEach
            edges.add(
                RelatedBuildEdge(
                    parentProjectId = projectId,
                    parentPipelineId = pipelineId,
                    parentBuildId = buildId,
                    parentBuildNum = buildNum,
                    parentStageId = task.stageId,
                    parentContainerId = task.containerId,
                    parentTaskId = task.taskId,
                    parentTaskName = task.taskName,
                    parentExecuteCount = task.executeCount,
                    positionCode = positionCodeMap[task.taskId],
                    childProjectId = subProjectId,
                    childPipelineId = childPipelineId,
                    childPipelineName = enrich?.pipelineName,
                    childBuildId = subBuildId,
                    childBuildNum = childBuild?.buildNum ?: enrich?.buildNum,
                    async = resolveAsync(task, subProjectId, childPipelineId, subBuildId)
                )
            )
        }
        return edges
    }

    private fun loadBuildInfo(
        projectId: String,
        buildId: String,
        buildInfoCache: MutableMap<String, BuildInfo?>?
    ): BuildInfo? {
        val key = "$projectId:$buildId"
        if (buildInfoCache != null && key in buildInfoCache) {
            return buildInfoCache[key]
        }
        val info = pipelineRuntimeService.getBuildInfo(projectId, buildId)
        buildInfoCache?.put(key, info)
        return info
    }

    /**
     * 快速判断某构建是否存在子流水线调用边（只扫任务列表，不读子构建 / record）。
     */
    fun hasChildCallEdge(
        projectId: String,
        buildId: String,
        preloadedTasks: Collection<PipelineBuildTask>? = null
    ): Boolean {
        val tasks = preloadedTasks ?: pipelineTaskService.listByBuildId(projectId, buildId)
        return tasks.any { task ->
            isSubPipelineCallTask(task) && !task.subBuildId.isNullOrBlank()
        }
    }

    private fun enrichFromRecord(task: PipelineBuildTask): SubPipelineBuildInfoLite? {
        val executeCount = task.executeCount ?: 1
        val record = runCatching {
            taskBuildRecordService.getTaskBuildRecord(
                projectId = task.projectId,
                pipelineId = task.pipelineId,
                buildId = task.buildId,
                taskId = task.taskId,
                executeCount = executeCount
            )
        }.getOrNull() ?: return null
        val info = record.taskVar["subPipelineBuildInfo"] as? Map<*, *> ?: return null
        return SubPipelineBuildInfoLite(
            projectId = info["projectId"]?.toString(),
            pipelineId = info["pipelineId"]?.toString(),
            buildId = info["buildId"]?.toString(),
            pipelineName = info["pipelineName"]?.toString(),
            buildNum = info["buildNum"]?.toString()?.toIntOrNull()
        )
    }

    private fun resolveAsync(
        task: PipelineBuildTask,
        childProjectId: String,
        childPipelineId: String,
        childBuildId: String
    ): Boolean {
        // 任务参数已显式带 asynchronous 时不再打子构建变量，去掉热路径 N+1
        readAsyncFromTaskParamsOrNull(task)?.let { return it }
        val runMode = pipelineRuntimeService.getBuildVariableService(
            projectId = childProjectId,
            pipelineId = childPipelineId,
            buildId = childBuildId,
            keys = setOf(PIPELINE_START_SUB_RUN_MODE)
        )[PIPELINE_START_SUB_RUN_MODE]
        return runMode.equals(ASYNC_RUN_MODE, ignoreCase = true)
    }

    private fun isSubPipelineCallTask(task: PipelineBuildTask): Boolean {
        val atomCode = task.atomCode
        if (!atomCode.isNullOrBlank() && subPipelineTaskService.supportAtomCode(atomCode)) {
            return true
        }
        return task.taskAtom == SubPipelineCallElement.TASK_ATOM ||
            task.taskType == SubPipelineCallElement.classType
    }

    companion object {
        private val logger = LoggerFactory.getLogger(SubPipelineCallRelationResolver::class.java)
        private const val ASYNC_RUN_MODE = "asyn"
        private const val ASYNC_PARAM = "asynchronous"
        private val PARENT_ANCHOR_KEYS = setOf(
            PIPELINE_START_PARENT_PROJECT_ID,
            PIPELINE_START_PARENT_PIPELINE_ID,
            PIPELINE_START_PARENT_BUILD_ID,
            PIPELINE_START_PARENT_BUILD_TASK_ID
        )

        /**
         * 从父任务参数判断是否异步：
         * - 内置 SubPipelineCallElement：taskParams["asynchronous"]
         * - 商店 SubPipelineExec：taskParams["data"]["input"]["asynchronous"]
         */
        fun readAsyncFromTaskParams(task: PipelineBuildTask): Boolean {
            return readAsyncFromTaskParamsOrNull(task) ?: false
        }

        /**
         * @return 参数显式存在时返回 true/false；键不存在返回 null（需回落其它来源）
         */
        fun readAsyncFromTaskParamsOrNull(task: PipelineBuildTask): Boolean? {
            val params = task.taskParams
            if (params.containsKey(ASYNC_PARAM)) {
                return parseBoolean(params[ASYNC_PARAM])
            }
            val dataMap = params["data"] as? Map<*, *> ?: return null
            val inputMap = dataMap["input"] as? Map<*, *> ?: return null
            if (!inputMap.containsKey(ASYNC_PARAM)) return null
            return parseBoolean(inputMap[ASYNC_PARAM])
        }

        fun parseBoolean(value: Any?): Boolean {
            return when (value) {
                is Boolean -> value
                is String -> value.equals("true", ignoreCase = true)
                else -> false
            }
        }

        /**
         * 按 taskSeq 顺序推导 stage-job 1-based 位码（如 2-1）。
         * 与前端 model 下标在绝大多数编排上一致；极端矩阵分裂场景前端仍可用 stageId/containerId 精确定位。
         */
        fun computePositionCodes(tasks: Collection<PipelineBuildTask>): Map<String, String> {
            if (tasks.isEmpty()) return emptyMap()
            val ordered = tasks.sortedBy { it.taskSeq }
            val stageOrder = linkedMapOf<String, Int>()
            val containerOrderInStage = mutableMapOf<String, LinkedHashMap<String, Int>>()
            ordered.forEach { task ->
                if (task.stageId !in stageOrder) {
                    stageOrder[task.stageId] = stageOrder.size + 1
                }
                val containers = containerOrderInStage.getOrPut(task.stageId) { linkedMapOf() }
                if (task.containerId !in containers) {
                    containers[task.containerId] = containers.size + 1
                }
            }
            return ordered.associate { task ->
                val stageIdx = stageOrder[task.stageId] ?: 1
                val containerIdx = containerOrderInStage[task.stageId]?.get(task.containerId) ?: 1
                task.taskId to "$stageIdx-$containerIdx"
            }
        }
    }

    private data class SubPipelineBuildInfoLite(
        val projectId: String?,
        val pipelineId: String?,
        val buildId: String?,
        val pipelineName: String?,
        val buildNum: Int?
    )
}
