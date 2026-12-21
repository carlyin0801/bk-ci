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
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CallChainClassifierTest {

    @Test
    fun `leaf failure is failure source`() {
        val root = node(
            "root",
            BuildStatus.FAILED,
            hasIndependentFailure = false,
            children = listOf(
                node("leaf", BuildStatus.FAILED, hasIndependentFailure = true)
            )
        )
        val result = CallChainClassifier.classify(root)
        assertEquals(CallChainNodeRole.PROPAGATED_FAILURE, result.roleByNodeKey["root"])
        assertEquals(CallChainNodeRole.FAILURE_SOURCE, result.roleByNodeKey["leaf"])
        assertEquals(listOf("leaf"), result.failureSourceKeys)
    }

    @Test
    fun `parent with independent failure and failed child both are failure sources`() {
        val root = node(
            "root",
            BuildStatus.FAILED,
            hasIndependentFailure = true,
            children = listOf(
                node("child", BuildStatus.FAILED, hasIndependentFailure = true)
            )
        )
        val result = CallChainClassifier.classify(root)
        assertEquals(CallChainNodeRole.FAILURE_SOURCE, result.roleByNodeKey["root"])
        assertEquals(CallChainNodeRole.FAILURE_SOURCE, result.roleByNodeKey["child"])
        // 分类器后序收集：先子后父；装配层会再按树前序重排给前端
        assertEquals(setOf("child", "root"), result.failureSourceKeys.toSet())
    }

    @Test
    fun `async failed child is async failure and excluded from failure sources`() {
        val root = node(
            "root",
            BuildStatus.SUCCEED,
            hasIndependentFailure = false,
            children = listOf(
                node(
                    "asyncChild",
                    BuildStatus.FAILED,
                    asyncFromParent = true,
                    hasIndependentFailure = true
                )
            )
        )
        val result = CallChainClassifier.classify(root)
        assertEquals(CallChainNodeRole.NORMAL, result.roleByNodeKey["root"])
        assertEquals(CallChainNodeRole.ASYNC_FAILURE, result.roleByNodeKey["asyncChild"])
        assertTrue(result.failureSourceKeys.isEmpty())
    }

    @Test
    fun `sync failed child makes parent propagated when parent has no independent failure`() {
        val root = node(
            "A",
            BuildStatus.FAILED,
            children = listOf(
                node(
                    "B",
                    BuildStatus.FAILED,
                    children = listOf(
                        node("E", BuildStatus.FAILED, hasIndependentFailure = true)
                    )
                )
            )
        )
        val result = CallChainClassifier.classify(root)
        assertEquals(CallChainNodeRole.PROPAGATED_FAILURE, result.roleByNodeKey["A"])
        assertEquals(CallChainNodeRole.PROPAGATED_FAILURE, result.roleByNodeKey["B"])
        assertEquals(CallChainNodeRole.FAILURE_SOURCE, result.roleByNodeKey["E"])
        assertEquals(listOf("E"), result.failureSourceKeys)
    }

    @Test
    fun `success tree has no failure roles`() {
        val root = node(
            "root",
            BuildStatus.SUCCEED,
            children = listOf(node("c1", BuildStatus.SUCCEED), node("c2", BuildStatus.RUNNING))
        )
        val result = CallChainClassifier.classify(root)
        assertTrue(result.failureSourceKeys.isEmpty())
        assertEquals(CallChainNodeRole.NORMAL, result.roleByNodeKey["root"])
        assertEquals(CallChainNodeRole.NORMAL, result.roleByNodeKey["c2"])
        assertTrue(CallChainClassifier.isRunningStatus(BuildStatus.RUNNING))
        assertFalse(CallChainClassifier.isFailureStatus(BuildStatus.CANCELED))
    }

    private fun node(
        key: String,
        status: BuildStatus,
        asyncFromParent: Boolean = false,
        hasIndependentFailure: Boolean = false,
        children: List<CallChainClassifier.NodeSignal> = emptyList()
    ) = CallChainClassifier.NodeSignal(
        nodeKey = key,
        status = status,
        asyncFromParent = asyncFromParent,
        hasIndependentFailure = hasIndependentFailure,
        children = children
    )
}
