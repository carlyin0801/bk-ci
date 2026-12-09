package com.tencent.devops.common.pipeline.utils

import com.tencent.devops.common.pipeline.Model
import com.tencent.devops.common.pipeline.container.Container
import com.tencent.devops.common.pipeline.container.NormalContainer
import com.tencent.devops.common.pipeline.container.Stage
import com.tencent.devops.common.pipeline.container.TriggerContainer
import com.tencent.devops.common.pipeline.container.VMBuildContainer
import com.tencent.devops.common.pipeline.enums.VMBaseOS
import com.tencent.devops.common.pipeline.option.JobControlOption
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeNodeStatus
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResource
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResourceType
import com.tencent.devops.common.pipeline.type.agent.CreateAgentIdDispatchType
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

class JobRuntimeResourceUtilsTest {

    private fun resourceJob(
        hashId: String,
        type: RuntimeResourceType? = null,
        id: String? = null,
        enabled: Boolean = true
    ) = VMBuildContainer(
        containerHashId = hashId,
        name = hashId,
        baseOS = VMBaseOS.ALL,
        jobControlOption = JobControlOption(enable = enabled),
        dispatchType = CreateAgentIdDispatchType(
            value = "\${{variables.BK_CI_NODE_AGENT_ID}}",
            workspace = null,
            dockerInfo = null,
            runtimeResourceType = type,
            runtimeResourceId = id
        )
    )

    private fun model(vararg jobs: Container) = Model(
        name = "m",
        desc = null,
        stages = listOf(
            Stage(id = "stage-1", containers = listOf(TriggerContainer())),
            Stage(id = "stage-2", containers = jobs.toList())
        )
    )

    private val env = RuntimeResource(type = RuntimeResourceType.AVATAR_GROUP, resourceId = "env-1")
    private val single = RuntimeResource(type = RuntimeResourceType.DESKTOP, resourceId = "ws-1")

    @Test
    fun needPipelineResourceOnlyCountsEnabledUnspecifiedJobs() {
        val allSpecified = model(
            resourceJob("c-1", RuntimeResourceType.AVATAR, "ws-1"),
            resourceJob("c-2", RuntimeResourceType.DESKTOP_GROUP, "env-1"),
            // 未启用的 Job 不计入
            resourceJob("c-3", enabled = false),
            // 无编译环境 Job 不参与
            NormalContainer(name = "cloud")
        )
        Assertions.assertFalse(JobRuntimeResourceUtils.needPipelineResource(allSpecified))
        Assertions.assertEquals(2, JobRuntimeResourceUtils.jobsWithOwnResource(allSpecified).size)

        val oneUsingPipeline = model(
            resourceJob("c-1", RuntimeResourceType.AVATAR, "ws-1"),
            resourceJob("c-2")
        )
        Assertions.assertTrue(JobRuntimeResourceUtils.needPipelineResource(oneUsingPipeline))
        Assertions.assertEquals(
            listOf("c-2"),
            JobRuntimeResourceUtils.jobsUsingPipelineResource(oneUsingPipeline).map { it.name }
        )
        Assertions.assertEquals("c-2", JobRuntimeResourceUtils.missingRuntimeResourceJobNames(oneUsingPipeline))
    }

    @Test
    fun runtimeNodeStatus() {
        val mixed = model(resourceJob("c-1", RuntimeResourceType.AVATAR, "ws-1"), resourceJob("c-2"))
        val allSpecified = model(resourceJob("c-1", RuntimeResourceType.AVATAR, "ws-1"))
        Assertions.assertEquals(
            RuntimeNodeStatus.NO_RESOURCE_JOB,
            JobRuntimeResourceUtils.runtimeNodeStatus(model(NormalContainer(name = "cloud")), env)
        )
        Assertions.assertEquals(
            RuntimeNodeStatus.ALL_JOBS_SPECIFIED,
            JobRuntimeResourceUtils.runtimeNodeStatus(allSpecified, null)
        )
        Assertions.assertEquals(RuntimeNodeStatus.RESOURCE_MISSING, JobRuntimeResourceUtils.runtimeNodeStatus(mixed, null))
        Assertions.assertEquals(RuntimeNodeStatus.RESOURCE_SINGLE, JobRuntimeResourceUtils.runtimeNodeStatus(mixed, single))
        JobRuntimeResourceUtils.runtimeNodeStatus(mixed, env).let {
            Assertions.assertEquals(RuntimeNodeStatus.RESOURCE_ENV_NEED_NODE, it)
            Assertions.assertTrue(it.nodeRequired)
        }
    }

    @Test
    fun typeWithoutObjectIsUsingPipelineAndInvalid() {
        val m = model(resourceJob("c-1", RuntimeResourceType.AVATAR, " "))
        Assertions.assertTrue(JobRuntimeResourceUtils.needPipelineResource(m))
        Assertions.assertEquals(
            JobRuntimeResourceUtils.InvalidReason.EMPTY,
            JobRuntimeResourceUtils.invalidJobResources(m).single().second
        )
    }

    @Test
    fun variableMustBeSingleReference() {
        Assertions.assertTrue(JobRuntimeResourceUtils.isValidVariableRef("\${{avatar}}"))
        Assertions.assertTrue(JobRuntimeResourceUtils.isValidVariableRef("\${{ variables.env_id }}"))
        Assertions.assertFalse(JobRuntimeResourceUtils.isValidVariableRef("\${{a}}-x"))
        Assertions.assertFalse(JobRuntimeResourceUtils.isValidVariableRef("\${{}}"))
        val m = model(resourceJob("c-1", RuntimeResourceType.AVATAR_GROUP, "\${{a}}\${{b}}"))
        Assertions.assertEquals(
            JobRuntimeResourceUtils.InvalidReason.BAD_VARIABLE,
            JobRuntimeResourceUtils.invalidJobResources(m).single().second
        )
        Assertions.assertTrue(
            JobRuntimeResourceUtils.invalidJobResources(
                model(resourceJob("c-1", RuntimeResourceType.AVATAR, "\${{a}}"))
            ).isEmpty()
        )
    }

    @Test
    fun jobRuntimeNodesRoundTrip() {
        val nodes = mapOf(
            "c-1" to JobRuntimeResourceUtils.JobRuntimeNode(agentHashId = "a1"),
            "c-2" to JobRuntimeResourceUtils.JobRuntimeNode(agentHashId = "a2", envHashId = "e1")
        )
        val parsed = JobRuntimeResourceUtils.parseJobRuntimeNodes(JobRuntimeResourceUtils.toJson(nodes))
        Assertions.assertEquals(nodes, parsed)
        Assertions.assertTrue(JobRuntimeResourceUtils.parseJobRuntimeNodes("not-json").isEmpty())
        Assertions.assertTrue(JobRuntimeResourceUtils.parseJobRuntimeNodes(null).isEmpty())
    }

    @Test
    fun memberType() {
        Assertions.assertEquals(RuntimeResourceType.AVATAR, RuntimeResourceType.AVATAR_GROUP.memberType)
        Assertions.assertEquals(RuntimeResourceType.DESKTOP, RuntimeResourceType.DESKTOP_GROUP.memberType)
        Assertions.assertEquals(RuntimeResourceType.DESKTOP, RuntimeResourceType.DESKTOP.memberType)
    }
}
