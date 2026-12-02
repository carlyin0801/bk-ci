package com.tencent.devops.process.yaml.transfer

import com.tencent.devops.common.pipeline.enums.ChannelCode
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResourceType
import com.tencent.devops.common.pipeline.type.agent.CreateAgentIdDispatchType
import com.tencent.devops.process.yaml.v3.models.job.Job
import com.tencent.devops.process.yaml.v3.models.job.RunsOn
import com.tencent.devops.process.yaml.v3.utils.ScriptYmlUtils
import io.mockk.mockk
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DispatchTransferJobResourceTest {

    private val dispatchTransfer = DispatchTransfer(mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true))

    private fun dispatch(runsOn: RunsOn) = dispatchTransfer.makeDispatchType(
        job = Job(runsOn = runsOn),
        buildTemplateAcrossInfo = null,
        channelCode = ChannelCode.CREATIVE_STREAM
    ).first as CreateAgentIdDispatchType

    @Test
    fun noRunsOnMeansUsingPipelineResource() {
        val d = dispatch(ScriptYmlUtils.formatRunsOn(null))
        Assertions.assertNull(d.runtimeResourceType)
        Assertions.assertFalse(d.hasJobRuntimeResource())
        // 历史写法 runs-on: windows 不算指定
        Assertions.assertFalse(dispatch(ScriptYmlUtils.formatRunsOn("windows")).hasJobRuntimeResource())
    }

    @Test
    fun eachKeyMapsToType() {
        dispatch(RunsOn(avatarId = "ws-a")).let {
            Assertions.assertEquals(RuntimeResourceType.AVATAR, it.runtimeResourceType)
            Assertions.assertEquals("ws-a", it.runtimeResourceId)
        }
        Assertions.assertEquals(RuntimeResourceType.DESKTOP, dispatch(RunsOn(desktopId = "ws-d")).runtimeResourceType)
        dispatch(RunsOn(poolId = "\${{env}}")).let {
            Assertions.assertEquals(RuntimeResourceType.AVATAR_GROUP, it.runtimeResourceType)
            Assertions.assertEquals("\${{env}}", it.runtimeResourceId)
        }
        dispatch(RunsOn(poolName = "my-env")).let {
            Assertions.assertNull(it.runtimeResourceId)
            Assertions.assertEquals("my-env", it.runtimeResourceName)
        }
    }

    @Test
    fun multipleKeysRejected() {
        assertThrows<PipelineTransferException> {
            dispatch(RunsOn(avatarId = "a", desktopId = "b"))
        }
    }
}
