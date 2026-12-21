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

import com.tencent.devops.common.api.util.MessageUtil
import com.tencent.devops.common.auth.api.AuthPermission
import com.tencent.devops.common.pipeline.enums.BuildStatus
import com.tencent.devops.common.pipeline.pojo.element.SubPipelineCallElement
import com.tencent.devops.common.web.utils.I18nUtil
import com.tencent.devops.process.constant.ProcessMessageCode
import com.tencent.devops.process.constant.ProcessMessageCode.BK_DETAIL
import com.tencent.devops.process.engine.pojo.BuildInfo
import com.tencent.devops.process.engine.pojo.PipelineBuildTask
import com.tencent.devops.process.engine.service.PipelineRepositoryService
import com.tencent.devops.process.engine.service.PipelineRuntimeService
import com.tencent.devops.process.engine.service.PipelineTaskService
import com.tencent.devops.process.engine.service.SubPipelineTaskService
import com.tencent.devops.process.permission.PipelinePermissionService
import com.tencent.devops.process.pojo.pipeline.callchain.CallChainBreadcrumbVO
import com.tencent.devops.process.pojo.pipeline.callchain.CallChainFailedTaskVO
import com.tencent.devops.process.pojo.pipeline.callchain.CallChainNodeRefVO
import com.tencent.devops.process.pojo.pipeline.callchain.CallChainNodeRole
import com.tencent.devops.process.pojo.pipeline.callchain.CallChainNodeVO
import com.tencent.devops.process.pojo.pipeline.callchain.CallChainParentLocateVO
import com.tencent.devops.process.pojo.pipeline.callchain.RelatedBuildSourceType
import com.tencent.devops.process.pojo.pipeline.callchain.SubPipelineCallChainVO
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service

/**
 * 子流水线调用链装配服务。
 *
 * 只读：不改写构建 / 任务历史数据；复用 PARENT_BUILD_ID、SUB_BUILD_ID、subPipelineBuildInfo。
 * 通过 [RelatedBuildRelationResolver] 扩展关联来源，本类只负责溯根、扩树、权限脱敏、失败源分类。
 */
@Service
class SubPipelineCallChainService @Autowired constructor(
    private val resolvers: List<RelatedBuildRelationResolver>,
    private val pipelineRuntimeService: PipelineRuntimeService,
    private val pipelineRepositoryService: PipelineRepositoryService,
    private val pipelineTaskService: PipelineTaskService,
    private val pipelinePermissionService: PipelinePermissionService,
    private val subPipelineTaskService: SubPipelineTaskService
) {

    fun getCallChain(
        userId: String,
        projectId: String,
        pipelineId: String,
        buildId: String,
        sourceType: RelatedBuildSourceType = RelatedBuildSourceType.SUB_PIPELINE_CALL,
        checkPermission: Boolean = true
    ): SubPipelineCallChainVO {
        if (checkPermission) {
            pipelinePermissionService.validPipelinePermission(
                userId = userId,
                projectId = projectId,
                pipelineId = pipelineId,
                permission = AuthPermission.VIEW,
                message = MessageUtil.getMessageByLocale(
                    ProcessMessageCode.ERROR_USER_NO_PERMISSION_GET_PIPELINE_INFO,
                    I18nUtil.getLanguage(userId),
                    arrayOf(userId, pipelineId, I18nUtil.getCodeLanMessage(BK_DETAIL))
                )
            )
        }

        val resolver = resolvers.firstOrNull { it.sourceType == sourceType }
            ?: return emptyChain(sourceType)
        val subResolver = resolver as? SubPipelineCallRelationResolver

        val entryBuild = pipelineRuntimeService.getBuildInfo(projectId, buildId)
            ?: return emptyChain(sourceType)

        val currentNodeKey = nodeKey(projectId, pipelineId, buildId)
        val buildCache = mutableMapOf<String, BuildInfo?>()
        buildCache[cacheKey(projectId, buildId)] = entryBuild
        val taskCache = mutableMapOf<String, Collection<PipelineBuildTask>>()
        val pipelineNameCache = mutableMapOf<String, String>()
        val permCache = mutableMapOf<String, Boolean>()
        permCache[permKey(projectId, pipelineId)] = true

        val rootRef = findRoot(resolver, projectId, pipelineId, buildId, entryBuild, buildCache)
        val entryIsRoot = rootRef.projectId == projectId && rootRef.buildId == buildId

        fun loadTasks(pId: String, bId: String): Collection<PipelineBuildTask> {
            val key = cacheKey(pId, bId)
            return taskCache.getOrPut(key) {
                pipelineTaskService.listByBuildId(pId, bId)
            }
        }

        // 无父无子：不是调用链场景。入口即根时只做一次轻量任务扫描，避免先 listChildEdges 再 expand 双倍开销
        if (entryIsRoot) {
            val entryTasks = loadTasks(projectId, buildId)
            val hasChild = subResolver?.hasChildCallEdge(projectId, buildId, entryTasks)
                ?: entryTasks.any { !it.subBuildId.isNullOrBlank() }
            if (!hasChild) {
                return emptyChain(sourceType)
            }
        }

        var truncated = false
        var nodeCount = 0
        val mutableNodes = linkedMapOf<String, MutableNode>()

        fun loadBuild(pId: String, bId: String): BuildInfo? {
            val key = cacheKey(pId, bId)
            if (key in buildCache) return buildCache[key]
            val info = pipelineRuntimeService.getBuildInfo(pId, bId)
            buildCache[key] = info
            return info
        }

        fun resolvePipelineName(pId: String, pipeId: String, hint: String?): String {
            if (!hint.isNullOrBlank()) return hint
            val key = permKey(pId, pipeId)
            return pipelineNameCache.getOrPut(key) {
                pipelineRepositoryService.getPipelineInfo(pId, pipeId)?.pipelineName ?: pipeId
            }
        }

        fun hasViewPermission(pId: String, pipeId: String): Boolean {
            val key = permKey(pId, pipeId)
            return permCache.getOrPut(key) {
                if (!checkPermission) true
                else pipelinePermissionService.checkPipelinePermission(
                    userId = userId,
                    projectId = pId,
                    pipelineId = pipeId,
                    permission = AuthPermission.VIEW
                )
            }
        }

        fun ensureNode(
            pId: String,
            pipeId: String,
            bId: String,
            pipelineNameHint: String?,
            buildNumHint: Int?,
            asyncFromParent: Boolean,
            parentLocate: CallChainParentLocateVO?,
            depth: Int
        ): MutableNode? {
            val key = nodeKey(pId, pipeId, bId)
            mutableNodes[key]?.let { return it }
            if (nodeCount >= MAX_NODES || depth > MAX_DEPTH) {
                truncated = true
                return null
            }
            nodeCount++
            val buildInfo = loadBuild(pId, bId)
            val cleaned = buildInfo == null
            val permitted = hasViewPermission(pId, pipeId)
            val pipelineName = resolvePipelineName(pId, pipeId, pipelineNameHint)
            val tasks = if (!cleaned && permitted) {
                loadTasks(pId, bId)
            } else {
                emptyList()
            }
            val independentFailure = hasIndependentFailure(tasks)
            val failedTask = findPrimaryFailedTask(tasks)
            val status = buildInfo?.status
            val node = MutableNode(
                nodeKey = key,
                projectId = pId,
                pipelineId = pipeId,
                pipelineName = pipelineName,
                buildId = if (cleaned) null else bId,
                buildNum = buildInfo?.buildNum ?: buildNumHint,
                status = status,
                executeTime = buildInfo?.executeTime,
                startTime = buildInfo?.startTime,
                endTime = buildInfo?.endTime,
                asyncFromParent = asyncFromParent,
                root = false,
                current = key == currentNodeKey,
                cleaned = cleaned,
                hasPermission = permitted,
                parentLocate = parentLocate,
                hasIndependentFailure = independentFailure,
                failedTask = failedTask,
                childrenKeys = mutableListOf()
            )
            mutableNodes[key] = node
            return node
        }

        fun expand(node: MutableNode, depth: Int) {
            if (node.cleaned || !node.hasPermission || node.buildId.isNullOrBlank()) return
            if (depth >= MAX_DEPTH) {
                truncated = true
                return
            }
            val tasks = loadTasks(node.projectId, node.buildId!!)
            val edges = resolver.listChildEdges(
                projectId = node.projectId,
                pipelineId = node.pipelineId,
                buildId = node.buildId!!,
                buildNum = node.buildNum,
                preloadedTasks = tasks,
                buildInfoCache = buildCache
            )
            edges.forEach { edge ->
                if (nodeCount >= MAX_NODES) {
                    truncated = true
                    return
                }
                val childKey = nodeKey(edge.childProjectId, edge.childPipelineId, edge.childBuildId)
                if (childKey in mutableNodes) {
                    // 理论上系统禁止循环调用；防御性跳过
                    return@forEach
                }
                val parentLocate = CallChainParentLocateVO(
                    projectId = edge.parentProjectId,
                    pipelineId = edge.parentPipelineId,
                    buildId = edge.parentBuildId,
                    buildNum = edge.parentBuildNum,
                    stageId = edge.parentStageId,
                    containerId = edge.parentContainerId,
                    taskId = edge.parentTaskId,
                    taskName = edge.parentTaskName,
                    executeCount = edge.parentExecuteCount,
                    positionCode = edge.positionCode
                )
                val child = ensureNode(
                    pId = edge.childProjectId,
                    pipeId = edge.childPipelineId,
                    bId = edge.childBuildId,
                    pipelineNameHint = edge.childPipelineName,
                    buildNumHint = edge.childBuildNum,
                    asyncFromParent = edge.async,
                    parentLocate = parentLocate,
                    depth = depth + 1
                ) ?: return@forEach
                node.childrenKeys.add(child.nodeKey)
                expand(child, depth + 1)
            }
        }

        val rootNode = ensureNode(
            pId = rootRef.projectId,
            pipeId = rootRef.pipelineId,
            bId = rootRef.buildId,
            pipelineNameHint = rootRef.pipelineName,
            buildNumHint = rootRef.buildNum,
            asyncFromParent = false,
            parentLocate = null,
            depth = 0
        ) ?: return emptyChain(sourceType)
        rootNode.root = true
        expand(rootNode, 0)

        // 从子入口进入时：若父任务 SUB_BUILD_ID 与主表 parent 指针短暂不一致，
        // 自上而下扩树可能漏掉当前节点；沿溯根路径自下而上补边，保证 current 必在树上。
        if (currentNodeKey !in mutableNodes) {
            val path = mutableListOf<Triple<String, String, String>>() // project, pipeline, build
            var pId = projectId
            var pipeId = pipelineId
            var bId = buildId
            path.add(Triple(pId, pipeId, bId))
            var guard = 0
            while (guard++ < MAX_DEPTH) {
                val anchor = resolver.resolveParentAnchor(pId, pipeId, bId) ?: break
                pId = anchor.parentProjectId
                pipeId = anchor.parentPipelineId
                bId = anchor.parentBuildId
                path.add(Triple(pId, pipeId, bId))
                if (nodeKey(pId, pipeId, bId) == rootNode.nodeKey) break
            }
            // path: entry → … → root；从靠近 root 的一端往下挂，保证父节点已存在
            for (i in path.lastIndex downTo 1) {
                val (parProject, parPipe, parBuild) = path[i]
                val (cProject, cPipe, cBuild) = path[i - 1]
                val parentNode = mutableNodes[nodeKey(parProject, parPipe, parBuild)] ?: continue
                val childKey = nodeKey(cProject, cPipe, cBuild)
                if (childKey in mutableNodes) {
                    if (childKey !in parentNode.childrenKeys) parentNode.childrenKeys.add(childKey)
                    continue
                }
                val parentTaskId = loadBuild(cProject, cBuild)?.parentTaskId
                val parentTasks = loadTasks(parProject, parBuild)
                val parentTask = parentTaskId?.let { tid ->
                    parentTasks.firstOrNull { it.taskId == tid }
                        ?: pipelineTaskService.getByTaskId(
                            projectId = parProject,
                            buildId = parBuild,
                            taskId = tid
                        )
                }
                val locate = parentTask?.let { task ->
                    CallChainParentLocateVO(
                        projectId = parProject,
                        pipelineId = parPipe,
                        buildId = parBuild,
                        buildNum = parentNode.buildNum,
                        stageId = task.stageId,
                        containerId = task.containerId,
                        taskId = task.taskId,
                        taskName = task.taskName,
                        executeCount = task.executeCount,
                        positionCode = SubPipelineCallRelationResolver.computePositionCodes(
                            parentTasks
                        )[task.taskId]
                    )
                }
                val async = parentTask?.let {
                    SubPipelineCallRelationResolver.readAsyncFromTaskParams(it)
                } ?: false
                val child = ensureNode(
                    pId = cProject,
                    pipeId = cPipe,
                    bId = cBuild,
                    pipelineNameHint = null,
                    buildNumHint = null,
                    asyncFromParent = async,
                    parentLocate = locate,
                    depth = path.lastIndex - i + 1
                ) ?: break
                if (child.nodeKey !in parentNode.childrenKeys) {
                    parentNode.childrenKeys.add(child.nodeKey)
                }
            }
            if (currentNodeKey !in mutableNodes) {
                logger.warn(
                    "CALL_CHAIN|current node missing after expand|current=$currentNodeKey|" +
                        "root=${rootNode.nodeKey}|truncated=$truncated"
                )
            }
        }

        val signalRoot = toSignal(rootNode, mutableNodes)
        val classified = CallChainClassifier.classify(signalRoot)
        val voRoot = toVO(rootNode, mutableNodes, classified.roleByNodeKey)
        val breadcrumbs = buildBreadcrumbs(voRoot, currentNodeKey)
        // 失败源 / 运行中均按树前序，便于侧栏 i/n 从上到下切换
        val failureSources = collectFailureSources(voRoot)
        val runningLeaves = collectRunningLeaves(voRoot)

        return SubPipelineCallChainVO(
            hasCallChain = true,
            sourceType = sourceType,
            sourceLabel = sourceLabelOf(sourceType),
            root = voRoot,
            rootNodeKey = rootNode.nodeKey,
            currentNodeKey = currentNodeKey,
            breadcrumbs = breadcrumbs,
            failureSources = failureSources,
            runningLeaves = runningLeaves,
            nodeCount = nodeCount,
            truncated = truncated,
            truncateHint = if (truncated) {
                "调用链节点过多或层级过深，已截断展示（上限节点 $MAX_NODES / 深度 $MAX_DEPTH）"
            } else {
                null
            }
        )
    }

    private fun findRoot(
        resolver: RelatedBuildRelationResolver,
        projectId: String,
        pipelineId: String,
        buildId: String,
        entryBuild: BuildInfo,
        buildCache: MutableMap<String, BuildInfo?>
    ): RootRef {
        var curProjectId = projectId
        var curPipelineId = pipelineId
        var curBuildId = buildId
        var curBuild = entryBuild
        var depth = 0
        val visited = mutableSetOf<String>()
        while (depth < MAX_DEPTH) {
            val key = cacheKey(curProjectId, curBuildId)
            if (!visited.add(key)) break
            val anchor = resolver.resolveParentAnchor(curProjectId, curPipelineId, curBuildId) ?: break
            val parentKey = cacheKey(anchor.parentProjectId, anchor.parentBuildId)
            val parentBuild = if (parentKey in buildCache) {
                buildCache[parentKey]
            } else {
                pipelineRuntimeService.getBuildInfo(anchor.parentProjectId, anchor.parentBuildId).also {
                    buildCache[parentKey] = it
                }
            } ?: break
            curProjectId = anchor.parentProjectId
            curPipelineId = anchor.parentPipelineId
            curBuildId = anchor.parentBuildId
            curBuild = parentBuild
            depth++
        }
        val name = pipelineRepositoryService.getPipelineInfo(curProjectId, curPipelineId)?.pipelineName
            ?: curPipelineId
        return RootRef(
            projectId = curProjectId,
            pipelineId = curPipelineId,
            buildId = curBuildId,
            buildNum = curBuild.buildNum,
            pipelineName = name
        )
    }

    private fun hasIndependentFailure(tasks: Collection<PipelineBuildTask>): Boolean {
        return tasks.any { task ->
            task.status.isFailure() && !isSubPipelineAtom(task)
        }
    }

    private fun findPrimaryFailedTask(tasks: Collection<PipelineBuildTask>): CallChainFailedTaskVO? {
        val failed = tasks.filter { it.status.isFailure() && !isSubPipelineAtom(it) }
            .minByOrNull { it.taskSeq }
            ?: return null
        return CallChainFailedTaskVO(
            stageId = failed.stageId,
            containerId = failed.containerId,
            taskId = failed.taskId,
            taskName = failed.taskName,
            atomCode = failed.atomCode
        )
    }

    private fun isSubPipelineAtom(task: PipelineBuildTask): Boolean {
        val atomCode = task.atomCode
        if (!atomCode.isNullOrBlank() && subPipelineTaskService.supportAtomCode(atomCode)) {
            return true
        }
        return task.taskAtom == SubPipelineCallElement.TASK_ATOM ||
            task.taskType == SubPipelineCallElement.classType
    }

    private fun toSignal(node: MutableNode, all: Map<String, MutableNode>): CallChainClassifier.NodeSignal {
        return CallChainClassifier.NodeSignal(
            nodeKey = node.nodeKey,
            status = node.status,
            asyncFromParent = node.asyncFromParent,
            hasIndependentFailure = node.hasIndependentFailure,
            children = node.childrenKeys.mapNotNull { all[it]?.let { child -> toSignal(child, all) } }
        )
    }

    private fun toVO(
        node: MutableNode,
        all: Map<String, MutableNode>,
        roles: Map<String, CallChainNodeRole>
    ): CallChainNodeVO {
        val role = roles[node.nodeKey] ?: CallChainNodeRole.NORMAL
        val canDrillDown = !node.cleaned && node.hasPermission && !node.buildId.isNullOrBlank()
        val linkHint = when {
            !node.hasPermission -> "无目标项目权限"
            node.cleaned -> "构建已清理，无法查看详情"
            else -> null
        }
        // 无权限：保留名称/构建号占位，清空可下钻字段与失败 Task，避免泄露详情
        val failedTask = if (node.hasPermission && role == CallChainNodeRole.FAILURE_SOURCE) {
            node.failedTask
        } else {
            null
        }
        return CallChainNodeVO(
            nodeKey = node.nodeKey,
            projectId = node.projectId,
            pipelineId = node.pipelineId,
            pipelineName = node.pipelineName,
            buildId = node.buildId,
            buildNum = node.buildNum,
            status = if (node.hasPermission) node.status?.name else null,
            executeTime = if (node.hasPermission) node.executeTime else null,
            startTime = if (node.hasPermission) node.startTime else null,
            endTime = if (node.hasPermission) node.endTime else null,
            async = node.asyncFromParent,
            root = node.root,
            current = node.current,
            role = role,
            canDrillDown = canDrillDown,
            canLocateParent = node.parentLocate != null && !node.root,
            cleaned = node.cleaned,
            hasPermission = node.hasPermission,
            linkHint = linkHint,
            parentLocate = node.parentLocate,
            failedTask = failedTask,
            children = node.childrenKeys.mapNotNull { key ->
                all[key]?.let { toVO(it, all, roles) }
            }
        )
    }

    private fun buildBreadcrumbs(root: CallChainNodeVO, currentNodeKey: String): List<CallChainBreadcrumbVO> {
        val path = mutableListOf<CallChainNodeVO>()
        fun dfs(node: CallChainNodeVO): Boolean {
            path.add(node)
            if (node.nodeKey == currentNodeKey) return true
            node.children.forEach { child ->
                if (dfs(child)) return true
            }
            path.removeAt(path.lastIndex)
            return false
        }
        if (!dfs(root)) {
            // 截断导致当前不在树上时，至少返回根
            return listOf(root.toBreadcrumb(current = false))
        }
        return path.map { it.toBreadcrumb(current = it.nodeKey == currentNodeKey) }
    }

    private fun CallChainNodeVO.toBreadcrumb(current: Boolean) = CallChainBreadcrumbVO(
        nodeKey = nodeKey,
        projectId = projectId,
        pipelineId = pipelineId,
        pipelineName = pipelineName,
        buildId = buildId,
        buildNum = buildNum,
        current = current,
        clickable = canDrillDown
    )

    private fun collectFailureSources(root: CallChainNodeVO): List<CallChainNodeRefVO> {
        val result = mutableListOf<CallChainNodeRefVO>()
        fun walk(node: CallChainNodeVO) {
            if (node.role == CallChainNodeRole.FAILURE_SOURCE && node.hasPermission && !node.cleaned) {
                result.add(
                    CallChainNodeRefVO(
                        nodeKey = node.nodeKey,
                        projectId = node.projectId,
                        pipelineId = node.pipelineId,
                        buildId = node.buildId,
                        buildNum = node.buildNum,
                        pipelineName = node.pipelineName,
                        failedTask = node.failedTask
                    )
                )
            }
            node.children.forEach { walk(it) }
        }
        walk(root)
        return result
    }

    private fun collectRunningLeaves(root: CallChainNodeVO): List<CallChainNodeRefVO> {
        val result = mutableListOf<CallChainNodeRefVO>()
        fun walk(node: CallChainNodeVO) {
            val isLeaf = node.children.isEmpty()
            val running = CallChainClassifier.isRunningStatus(
                node.status?.let { runCatching { BuildStatus.valueOf(it) }.getOrNull() }
            )
            if (isLeaf && running && node.hasPermission && !node.cleaned) {
                result.add(
                    CallChainNodeRefVO(
                        nodeKey = node.nodeKey,
                        projectId = node.projectId,
                        pipelineId = node.pipelineId,
                        buildId = node.buildId,
                        buildNum = node.buildNum,
                        pipelineName = node.pipelineName
                    )
                )
            }
            node.children.forEach { walk(it) }
        }
        walk(root)
        return result
    }

    private fun emptyChain(sourceType: RelatedBuildSourceType) = SubPipelineCallChainVO(
        hasCallChain = false,
        sourceType = sourceType,
        sourceLabel = sourceLabelOf(sourceType)
    )

    private fun sourceLabelOf(sourceType: RelatedBuildSourceType) = when (sourceType) {
        RelatedBuildSourceType.SUB_PIPELINE_CALL -> "子流水线调用"
    }

    private data class RootRef(
        val projectId: String,
        val pipelineId: String,
        val buildId: String,
        val buildNum: Int?,
        val pipelineName: String
    )

    private data class MutableNode(
        val nodeKey: String,
        val projectId: String,
        val pipelineId: String,
        val pipelineName: String,
        val buildId: String?,
        val buildNum: Int?,
        val status: BuildStatus?,
        val executeTime: Long?,
        val startTime: Long?,
        val endTime: Long?,
        val asyncFromParent: Boolean,
        var root: Boolean,
        val current: Boolean,
        val cleaned: Boolean,
        val hasPermission: Boolean,
        val parentLocate: CallChainParentLocateVO?,
        val hasIndependentFailure: Boolean,
        val failedTask: CallChainFailedTaskVO?,
        val childrenKeys: MutableList<String>
    )

    companion object {
        private val logger = LoggerFactory.getLogger(SubPipelineCallChainService::class.java)
        const val MAX_DEPTH = 20
        const val MAX_NODES = 200

        fun nodeKey(projectId: String, pipelineId: String, buildId: String) =
            "$projectId:$pipelineId:$buildId"

        private fun cacheKey(projectId: String, buildId: String) = "$projectId:$buildId"

        private fun permKey(projectId: String, pipelineId: String) = "$projectId:$pipelineId"
    }
}
