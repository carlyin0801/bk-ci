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

package com.tencent.devops.process.pojo.pipeline.callchain

import io.swagger.v3.oas.annotations.media.Schema

/**
 * 调用链树节点（构建实例粒度）。
 */
@Schema(title = "调用链节点")
data class CallChainNodeVO(
    @get:Schema(title = "节点唯一键 projectId:pipelineId:buildId（无 buildId 时用占位）", required = true)
    val nodeKey: String,
    @get:Schema(title = "项目ID", required = true)
    val projectId: String,
    @get:Schema(title = "流水线ID", required = true)
    val pipelineId: String,
    @get:Schema(title = "流水线名称", required = true)
    val pipelineName: String,
    @get:Schema(title = "构建ID；已清理时为空", required = false)
    val buildId: String? = null,
    @get:Schema(title = "构建号", required = false)
    val buildNum: Int? = null,
    @get:Schema(title = "构建状态（BuildStatus.name）；无权限/已清理时可能为空", required = false)
    val status: String? = null,
    @get:Schema(title = "执行耗时（毫秒）", required = false)
    val executeTime: Long? = null,
    @get:Schema(title = "开始时间（毫秒时间戳）", required = false)
    val startTime: Long? = null,
    @get:Schema(title = "结束时间（毫秒时间戳）", required = false)
    val endTime: Long? = null,
    @get:Schema(title = "相对直接父是否为异步调用", required = true)
    val async: Boolean = false,
    @get:Schema(title = "是否为整棵链的根节点", required = true)
    val root: Boolean = false,
    @get:Schema(title = "是否为当前请求的 focus 节点", required = true)
    val current: Boolean = false,
    @get:Schema(title = "语义角色", required = true)
    val role: CallChainNodeRole = CallChainNodeRole.NORMAL,
    @get:Schema(title = "是否可同页下钻打开详情", required = true)
    val canDrillDown: Boolean = true,
    @get:Schema(title = "是否可回父画布定位调用步骤", required = true)
    val canLocateParent: Boolean = false,
    @get:Schema(title = "构建是否已清理 / 删除", required = true)
    val cleaned: Boolean = false,
    @get:Schema(title = "当前用户是否有目标流水线查看权限", required = true)
    val hasPermission: Boolean = true,
    @get:Schema(title = "不可下钻 / 无权限时的提示文案", required = false)
    val linkHint: String? = null,
    @get:Schema(title = "父内定位（非根节点）", required = false)
    val parentLocate: CallChainParentLocateVO? = null,
    @get:Schema(title = "失败源时建议打开的失败 Task", required = false)
    val failedTask: CallChainFailedTaskVO? = null,
    @get:Schema(title = "子节点（同父下按任务顺序）", required = true)
    val children: List<CallChainNodeVO> = emptyList()
)
