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

import com.tencent.devops.common.pipeline.enums.BuildStatus
import com.tencent.devops.process.pojo.pipeline.callchain.CallChainNodeRole

/**
 * 调用链节点失败语义分类（纯函数，便于单测）。
 *
 * 分类规则：
 * - 失败源：自身失败，且（没有失败的同步子，或自身有非子流水线调用步骤失败）
 * - 传导失败：自身失败，有失败的同步子，且自身没有独立失败步骤
 * - 异步失败：相对直接父为异步且自身失败 —— 不进失败源 CTA / i/n
 * - 父「既自身失败又有失败子」时，父与更深失败源可同时计入失败源列表
 */
object CallChainClassifier {

    data class NodeSignal(
        val nodeKey: String,
        val status: BuildStatus?,
        val asyncFromParent: Boolean,
        val hasIndependentFailure: Boolean,
        val children: List<NodeSignal> = emptyList()
    )

    data class ClassifyResult(
        val roleByNodeKey: Map<String, CallChainNodeRole>,
        val failureSourceKeys: List<String>
    )

    fun classify(root: NodeSignal): ClassifyResult {
        val roleByNodeKey = linkedMapOf<String, CallChainNodeRole>()
        val failureSourceKeys = mutableListOf<String>()
        walk(root, roleByNodeKey, failureSourceKeys)
        return ClassifyResult(
            roleByNodeKey = roleByNodeKey,
            failureSourceKeys = failureSourceKeys
        )
    }

    private fun walk(
        node: NodeSignal,
        roleByNodeKey: MutableMap<String, CallChainNodeRole>,
        failureSourceKeys: MutableList<String>
    ) {
        node.children.forEach { walk(it, roleByNodeKey, failureSourceKeys) }

        val failedSyncChildren = node.children.filter { child ->
            !child.asyncFromParent && isFailureStatus(child.status)
        }
        val role = when {
            node.asyncFromParent && isFailureStatus(node.status) -> CallChainNodeRole.ASYNC_FAILURE
            !isFailureStatus(node.status) -> CallChainNodeRole.NORMAL
            node.hasIndependentFailure || failedSyncChildren.isEmpty() -> CallChainNodeRole.FAILURE_SOURCE
            else -> CallChainNodeRole.PROPAGATED_FAILURE
        }
        roleByNodeKey[node.nodeKey] = role
        if (role == CallChainNodeRole.FAILURE_SOURCE) {
            failureSourceKeys.add(node.nodeKey)
        }
    }

    fun isFailureStatus(status: BuildStatus?): Boolean = status?.isFailure() == true

    fun isRunningStatus(status: BuildStatus?): Boolean = status?.isRunning() == true
}
