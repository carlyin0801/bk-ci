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
 * 调用链节点语义角色：失败源、传导失败、异步失败等导航语义。
 *
 * 与构建状态正交：状态用 [CallChainNodeVO.status] 表达，角色只描述「失败源 / 传导 / 异步失败」等导航语义。
 */
@Schema(title = "调用链节点语义角色")
enum class CallChainNodeRole {
    @Schema(title = "普通节点（成功 / 运行中 / 取消等，无失败语义标签）")
    NORMAL,

    @Schema(title = "失败源：自身产生了独立失败")
    FAILURE_SOURCE,

    @Schema(title = "传导失败：自身失败但仅由同步子调用失败连带变红")
    PROPAGATED_FAILURE,

    @Schema(title = "异步失败：异步调用的子在父结算后失败，不进失败源 CTA")
    ASYNC_FAILURE
}
