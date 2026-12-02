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

package com.tencent.devops.common.pipeline.pojo.setting

import io.swagger.v3.oas.annotations.media.Schema

@Schema(title = "启动时是否需要指定运行节点")
enum class RuntimeNodeStatus {
    @Schema(title = "没有将要运行、可按运行资源派发的 Job")
    NO_RESOURCE_JOB,

    @Schema(title = "每个将要运行的 Job 都已指定运行资源，不必填写")
    ALL_JOBS_SPECIFIED,

    @Schema(title = "运行资源是单台机器，不必填写")
    RESOURCE_SINGLE,

    @Schema(title = "运行资源是环境，且仍有 Job 使用它，必须指定")
    RESOURCE_ENV_NEED_NODE,

    @Schema(title = "未填写运行资源，且仍有 Job 未指定，不能执行")
    RESOURCE_MISSING;

    /** 启动时是否必须指定运行节点（定时为启动范围） */
    val nodeRequired: Boolean get() = this == RESOURCE_ENV_NEED_NODE
}
