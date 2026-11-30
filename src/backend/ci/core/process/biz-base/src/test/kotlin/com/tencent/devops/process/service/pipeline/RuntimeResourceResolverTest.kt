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

package com.tencent.devops.process.service.pipeline

import com.tencent.devops.common.api.enums.AgentStatus
import com.tencent.devops.common.api.pojo.AgentResult
import com.tencent.devops.common.api.pojo.Result
import com.tencent.devops.common.client.Client
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResourceType
import com.tencent.devops.common.web.utils.I18nUtil
import com.tencent.devops.environment.api.ServiceEnvironmentResource
import com.tencent.devops.environment.api.ServiceNodeResource
import com.tencent.devops.environment.api.thirdpartyagent.ServiceThirdPartyAgentResource
import com.tencent.devops.environment.pojo.EnvWithPermission
import com.tencent.devops.environment.pojo.NodeWithPermission
import com.tencent.devops.environment.pojo.enums.CreateEnvType
import com.tencent.devops.environment.pojo.thirdpartyagent.ThirdPartyAgent
import com.tencent.devops.environment.pojo.thirdpartyagent.create.AgentPropsSource
import com.tencent.devops.process.constant.ProcessMessageCode
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 覆盖 [RuntimeResourceResolver.buildNodeNotInEnvException] 在运行资源类型变更与同类型移出场景下的报错区分。
 */
class RuntimeResourceResolverTest {

    private val client: Client = mockk()
    private val agentResource: ServiceThirdPartyAgentResource = mockk()
    private val nodeResource: ServiceNodeResource = mockk()
    private val envResource: ServiceEnvironmentResource = mockk()
    private val resolver = RuntimeResourceResolver(client)

    @BeforeEach
    fun setUp() {
        every { client.get(ServiceThirdPartyAgentResource::class) } returns agentResource
        every { client.get(ServiceNodeResource::class) } returns nodeResource
        every { client.get(ServiceEnvironmentResource::class) } returns envResource
        mockkObject(I18nUtil)
        every {
            I18nUtil.getCodeLanMessage(
                messageCode = any(),
                language = any(),
                params = any(),
                defaultMessage = any(),
                checkUrlDecoder = any(),
                channel = any()
            )
        } answers { arg<String?>(3) ?: arg(0) }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(I18nUtil)
    }

    @Test
    fun `数字分身节点落入云桌面环境时应提示类型不匹配且不再重复查询环境详情`() {
        mockNode("agent-avatar", "node-1", displayName = "分身节点A", source = AgentPropsSource.REMOTEDEV)

        val ex = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-desktop",
            agentHashId = "agent-avatar",
            resourceName = "云桌面环境B",
            resourceType = RuntimeResourceType.DESKTOP_GROUP
        )

        assertEquals(ProcessMessageCode.ERROR_RUNTIME_RESOURCE_NODE_TYPE_MISMATCH, ex.errorCode)
        assertArrayEquals(arrayOf("分身节点A", "数字分身", "云桌面环境B", "云桌面环境"), ex.params)
        verify(exactly = 0) { envResource.get(any(), any(), any(), any()) }
    }

    @Test
    fun `云桌面节点落入数字分身环境时应提示类型不匹配`() {
        mockNode("agent-desktop", "node-2", displayName = "云桌面节点A", source = AgentPropsSource.CLOUD_DESKTOP_NODE)

        val ex = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-avatar",
            agentHashId = "agent-desktop",
            resourceName = "数字分身环境B",
            resourceType = RuntimeResourceType.AVATAR_GROUP
        )

        assertEquals(ProcessMessageCode.ERROR_RUNTIME_RESOURCE_NODE_TYPE_MISMATCH, ex.errorCode)
        assertArrayEquals(arrayOf("云桌面节点A", "云桌面", "数字分身环境B", "数字分身环境"), ex.params)
    }

    @Test
    fun `历史重放未带设置类型时应通过环境服务反查环境类型并识别不匹配`() {
        mockNode("agent-avatar", "node-1", displayName = "团队分身", source = AgentPropsSource.IEG_IMATE)
        mockEnv("env-desktop", name = "历史云桌面环境", nodeSource = CreateEnvType.CLOUD_DESKTOP_NODE)

        val ex = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-desktop",
            agentHashId = "agent-avatar",
            resourceName = null,
            resourceType = null
        )

        assertEquals(ProcessMessageCode.ERROR_RUNTIME_RESOURCE_NODE_TYPE_MISMATCH, ex.errorCode)
        assertArrayEquals(arrayOf("团队分身", "数字分身", "历史云桌面环境", "云桌面环境"), ex.params)
    }

    @Test
    fun `节点与环境同属数字分身类型时沿用不在环境内提示`() {
        mockNode("agent-avatar", "node-1", displayName = "分身节点A", source = AgentPropsSource.IEG_IMATE)

        val ex = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-avatar",
            agentHashId = "agent-avatar",
            resourceName = "数字分身环境B",
            resourceType = RuntimeResourceType.AVATAR_GROUP
        )

        assertEquals(ProcessMessageCode.ERROR_RUNTIME_RESOURCE_NODE_NOT_IN_ENV, ex.errorCode)
        assertArrayEquals(arrayOf("分身节点A", "数字分身环境B"), ex.params)
    }

    @Test
    fun `节点已被删除或无来源信息时沿用不在环境内提示并退回展示agentHashId`() {
        every { agentResource.getAgentById("proj", "agent-gone") } returns AgentResult(
            status = AgentStatus.DELETE,
            data = null
        )

        val ex = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-desktop",
            agentHashId = "agent-gone",
            resourceName = "云桌面环境B",
            resourceType = RuntimeResourceType.DESKTOP_GROUP
        )

        assertEquals(ProcessMessageCode.ERROR_RUNTIME_RESOURCE_NODE_NOT_IN_ENV, ex.errorCode)
        assertArrayEquals(arrayOf("agent-gone", "云桌面环境B"), ex.params)
    }

    @Test
    fun `存量未限定类型环境时沿用不在环境内提示`() {
        mockNode("agent-avatar", "node-1", displayName = "分身节点A", source = AgentPropsSource.REMOTEDEV)
        mockEnv("env-legacy", name = "存量环境", nodeSource = null)

        val ex = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-legacy",
            agentHashId = "agent-avatar",
            resourceName = null,
            resourceType = null
        )

        assertEquals(ProcessMessageCode.ERROR_RUNTIME_RESOURCE_NODE_NOT_IN_ENV, ex.errorCode)
        assertArrayEquals(arrayOf("分身节点A", "存量环境"), ex.params)
    }

    @Test
    fun `定时触发发布校验按自定义错误码区分类型不匹配与同类型不在环境内`() {
        mockNode("agent-avatar", "node-1", displayName = "分身节点A", source = AgentPropsSource.REMOTEDEV)

        val mismatchEx = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-desktop",
            agentHashId = "agent-avatar",
            resourceName = "云桌面环境B",
            resourceType = RuntimeResourceType.DESKTOP_GROUP,
            notInEnvErrorCode = ProcessMessageCode.ERROR_TIMER_TRIGGER_NODE_NOT_IN_ENV,
            typeMismatchErrorCode = ProcessMessageCode.ERROR_TIMER_TRIGGER_NODE_TYPE_MISMATCH
        )
        assertEquals(ProcessMessageCode.ERROR_TIMER_TRIGGER_NODE_TYPE_MISMATCH, mismatchEx.errorCode)
        assertArrayEquals(arrayOf("分身节点A", "数字分身", "云桌面环境B", "云桌面环境"), mismatchEx.params)

        val sameTypeEx = resolver.buildNodeNotInEnvException(
            projectId = "proj",
            userId = "tester",
            envHashId = "env-avatar",
            agentHashId = "agent-avatar",
            resourceName = "数字分身环境B",
            resourceType = RuntimeResourceType.AVATAR_GROUP,
            notInEnvErrorCode = ProcessMessageCode.ERROR_TIMER_TRIGGER_NODE_NOT_IN_ENV,
            typeMismatchErrorCode = ProcessMessageCode.ERROR_TIMER_TRIGGER_NODE_TYPE_MISMATCH
        )
        assertEquals(ProcessMessageCode.ERROR_TIMER_TRIGGER_NODE_NOT_IN_ENV, sameTypeEx.errorCode)
        assertArrayEquals(arrayOf("分身节点A", "数字分身环境B"), sameTypeEx.params)
    }

    private fun mockNode(
        agentHashId: String,
        nodeHashId: String,
        displayName: String,
        source: AgentPropsSource?
    ) {
        val agent = mockk<ThirdPartyAgent>(relaxed = true) {
            every { nodeId } returns nodeHashId
        }
        val node = mockk<NodeWithPermission>(relaxed = true) {
            every { this@mockk.displayName } returns displayName
            every { name } returns "host-$nodeHashId"
            every { createWorkspaceSource } returns source
        }
        every { agentResource.getAgentById("proj", agentHashId) } returns AgentResult(
            status = AgentStatus.IMPORT_OK,
            data = agent
        )
        every {
            nodeResource.listByHashIds("tester", "proj", listOf(nodeHashId), false)
        } returns Result(listOf(node))
    }

    private fun mockEnv(
        envHashId: String,
        name: String,
        nodeSource: CreateEnvType?
    ) {
        val env = mockk<EnvWithPermission>(relaxed = true) {
            every { this@mockk.name } returns name
            every { this@mockk.nodeSource } returns nodeSource
        }
        every { envResource.get("tester", "proj", envHashId, false) } returns Result(env)
    }
}
