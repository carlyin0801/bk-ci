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
import com.tencent.devops.process.engine.pojo.PipelineBuildTask
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SubPipelineCallRelationResolverTest {

    @Test
    fun `computePositionCodes follows stage and container order`() {
        val tasks = listOf(
            task("t1", stageId = "stage-1", containerId = "c1", taskSeq = 1),
            task("t2", stageId = "stage-1", containerId = "c2", taskSeq = 2),
            task("t3", stageId = "stage-2", containerId = "c3", taskSeq = 3),
            task("t4", stageId = "stage-2", containerId = "c3", taskSeq = 4)
        )
        val codes = SubPipelineCallRelationResolver.computePositionCodes(tasks)
        assertEquals("1-1", codes["t1"])
        assertEquals("1-2", codes["t2"])
        assertEquals("2-1", codes["t3"])
        assertEquals("2-1", codes["t4"])
    }

    @Test
    fun `readAsyncFromTaskParams supports builtin and market plugin shapes`() {
        val builtin = task(
            "t1",
            taskParams = mutableMapOf("asynchronous" to true)
        )
        assertTrue(SubPipelineCallRelationResolver.readAsyncFromTaskParams(builtin))

        val market = task(
            "t2",
            taskParams = mutableMapOf(
                "data" to mapOf("input" to mapOf("asynchronous" to "true"))
            )
        )
        assertTrue(SubPipelineCallRelationResolver.readAsyncFromTaskParams(market))

        val sync = task("t3", taskParams = mutableMapOf("asynchronous" to false))
        assertFalse(SubPipelineCallRelationResolver.readAsyncFromTaskParams(sync))
    }

    @Test
    fun `readAsyncFromTaskParamsOrNull is null when key absent`() {
        val noKey = task("t1", taskParams = mutableMapOf("other" to 1))
        assertNull(SubPipelineCallRelationResolver.readAsyncFromTaskParamsOrNull(noKey))

        val explicitFalse = task("t2", taskParams = mutableMapOf("asynchronous" to false))
        assertEquals(false, SubPipelineCallRelationResolver.readAsyncFromTaskParamsOrNull(explicitFalse))
    }

    private fun task(
        taskId: String,
        stageId: String = "stage-1",
        containerId: String = "c1",
        taskSeq: Int = 1,
        taskParams: MutableMap<String, Any> = mutableMapOf()
    ) = PipelineBuildTask(
        projectId = "p1",
        pipelineId = "pipe1",
        buildId = "b1",
        stageId = stageId,
        containerId = containerId,
        containerHashId = null,
        containerType = "vmBuild",
        taskSeq = taskSeq,
        taskId = taskId,
        taskName = taskId,
        taskType = "marketBuild",
        taskAtom = "marketBuild",
        status = BuildStatus.SUCCEED,
        taskParams = taskParams,
        additionalOptions = null,
        starter = "u1",
        approver = null,
        subProjectId = null,
        subBuildId = null
    )
}
