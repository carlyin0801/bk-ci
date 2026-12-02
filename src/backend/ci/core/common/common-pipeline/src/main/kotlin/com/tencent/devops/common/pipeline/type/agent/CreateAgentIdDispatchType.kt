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

package com.tencent.devops.common.pipeline.type.agent

import com.fasterxml.jackson.annotation.JsonIgnore
import com.tencent.devops.common.api.util.EnvUtils
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResource
import com.tencent.devops.common.pipeline.pojo.setting.RuntimeResourceType
import com.tencent.devops.common.pipeline.type.BuildType
import com.tencent.devops.common.pipeline.type.DispatchType
import io.swagger.v3.oas.annotations.media.Schema

data class CreateAgentIdDispatchType(
    override var value: String,
    var envHashId: String? = "\${{variables.BK_CI_NODE_ENV_HASH_ID}}",
    var workspace: String?,
    val dockerInfo: ThirdPartyAgentDockerInfo?,
    @get:Schema(title = "Job 自己指定的运行资源类型，为空表示使用流水线设置上的运行资源", required = false)
    var runtimeResourceType: RuntimeResourceType? = null,
    @get:Schema(
        title = "Job 自己指定的运行资源标识：单台机器为工作空间名，环境为环境hashId，可写成变量",
        required = false
    )
    var runtimeResourceId: String? = null,
    @get:Schema(title = "Job 自己指定的运行资源名称，仅用于展示", required = false)
    var runtimeResourceName: String? = null
) : DispatchType(value) {
    override fun cleanDataBeforeSave() {
        this.value = this.value.trim()
        this.runtimeResourceId = this.runtimeResourceId?.trim()
    }

    override fun replaceField(variables: Map<String, String>) {
        envHashId = EnvUtils.parseEnv(envHashId, variables)
        if (!workspace.isNullOrBlank()) {
            workspace = EnvUtils.parseEnv(workspace!!, variables)
        }
        dockerInfo?.replaceField(variables)
    }

    override fun buildType() = BuildType.valueOf(BuildType.CREATE_AGENT_ID.name)

    /** Job 是否自己指定了运行资源。只选了类型、没填对象的不算，保存时会被拦下 */
    @JsonIgnore
    fun hasJobRuntimeResource(): Boolean = runtimeResourceType != null && !runtimeResourceId.isNullOrBlank()

    /** Job 自己指定的运行资源，未指定时为 null */
    fun jobRuntimeResource(): RuntimeResource? = if (hasJobRuntimeResource()) {
        RuntimeResource(
            type = runtimeResourceType,
            resourceId = runtimeResourceId,
            resourceName = runtimeResourceName
        )
    } else {
        null
    }
}
