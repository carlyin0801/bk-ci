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

package com.tencent.devops.process.engine.extend

import com.tencent.devops.common.api.check.Preconditions
import com.tencent.devops.common.api.exception.ErrorCodeException
import com.tencent.devops.common.api.pojo.OS
import com.tencent.devops.common.api.util.JsonUtil
import com.tencent.devops.common.client.Client
import com.tencent.devops.common.pipeline.Model
import com.tencent.devops.common.pipeline.container.Container
import com.tencent.devops.common.pipeline.container.NormalContainer
import com.tencent.devops.common.pipeline.container.Stage
import com.tencent.devops.common.pipeline.container.TriggerContainer
import com.tencent.devops.common.pipeline.container.VMBuildContainer
import com.tencent.devops.common.pipeline.dialect.IPipelineDialect
import com.tencent.devops.common.pipeline.enums.JobRunCondition
import com.tencent.devops.common.pipeline.enums.StageRunCondition
import com.tencent.devops.common.pipeline.extend.ModelCheckPlugin
import com.tencent.devops.common.pipeline.pojo.BuildFormProperty
import com.tencent.devops.common.pipeline.pojo.PipelineRunEnvOsCheckParam
import com.tencent.devops.common.pipeline.pojo.element.Element
import com.tencent.devops.common.pipeline.pojo.element.ElementAdditionalOptions
import com.tencent.devops.common.pipeline.pojo.element.JobPostRunWhen
import com.tencent.devops.common.pipeline.pojo.element.RunCondition
import com.tencent.devops.common.pipeline.pojo.element.agent.ManualReviewUserTaskElement
import com.tencent.devops.common.pipeline.pojo.element.atom.BeforeDeleteParam
import com.tencent.devops.common.pipeline.pojo.element.atom.ElementBatchCheckParam
import com.tencent.devops.common.pipeline.pojo.element.atom.ElementHolder
import com.tencent.devops.common.pipeline.pojo.element.market.MarketBuildAtomElement
import com.tencent.devops.common.pipeline.pojo.element.market.MarketBuildLessAtomElement
import com.tencent.devops.common.pipeline.pojo.element.market.MarketEventAtomElement
import com.tencent.devops.common.pipeline.pojo.element.quality.QualityGateInElement
import com.tencent.devops.common.pipeline.pojo.element.quality.QualityGateOutElement
import com.tencent.devops.common.pipeline.pojo.setting.PipelineSetting
import com.tencent.devops.common.pipeline.pojo.setting.Subscription
import com.tencent.devops.common.pipeline.utils.StepConditionSyntaxChecker
import com.tencent.devops.common.pipeline.utils.PostStepsNormalizer
import com.tencent.devops.process.constant.ProcessMessageCode
import com.tencent.devops.process.constant.ProcessMessageCode.ERROR_INCORRECT_NOTIFICATION_MESSAGE_CONTENT
import com.tencent.devops.process.engine.atom.AtomUtils
import com.tencent.devops.process.engine.atom.plugin.IElementBizPluginService
import com.tencent.devops.process.engine.common.Timeout
import com.tencent.devops.process.engine.service.PipelineRepositoryService.Companion.checkParam
import com.tencent.devops.process.engine.utils.PipelineUtils
import com.tencent.devops.process.plugin.load.ContainerBizRegistrar
import com.tencent.devops.process.plugin.load.ElementBizRegistrar
import com.tencent.devops.process.pojo.config.JobCommonSettingConfig
import com.tencent.devops.process.pojo.config.PipelineCommonSettingConfig
import com.tencent.devops.process.pojo.config.StageCommonSettingConfig
import com.tencent.devops.process.pojo.config.TaskCommonSettingConfig
import com.tencent.devops.process.utils.DependOnUtils
import com.tencent.devops.process.utils.KEY_JOB
import com.tencent.devops.process.utils.KEY_POST_TASK
import com.tencent.devops.process.utils.KEY_STAGE
import com.tencent.devops.process.utils.KEY_TASK
import com.tencent.devops.process.service.PipelineVarOverflowConfig
import com.tencent.devops.process.utils.PIPELINE_CONDITION_EXPRESSION_LENGTH_MAX
import com.tencent.devops.process.utils.PIPELINE_ID
import com.tencent.devops.process.utils.PIPELINE_VARIABLES_STRING_LENGTH_MAX
import com.tencent.devops.process.utils.PROJECT_NAME
import com.tencent.devops.process.utils.PipelineVarUtil
import com.tencent.devops.store.pojo.common.KEY_INPUT
import com.tencent.devops.store.pojo.common.StoreParam
import com.tencent.devops.store.pojo.common.version.StoreVersion
import org.slf4j.LoggerFactory

@Suppress("ComplexMethod", "ComplexCondition")
open class DefaultModelCheckPlugin constructor(
    open val client: Client,
    open val pipelineCommonSettingConfig: PipelineCommonSettingConfig,
    open val stageCommonSettingConfig: StageCommonSettingConfig,
    open val jobCommonSettingConfig: JobCommonSettingConfig,
    open val taskCommonSettingConfig: TaskCommonSettingConfig,
    open val elementBizPluginServices: List<IElementBizPluginService>,
    open val pipelineVarOverflowConfig: PipelineVarOverflowConfig
) : ModelCheckPlugin {

    override fun checkModelIntegrity(
        model: Model,
        projectId: String?,
        userId: String,
        isTemplate: Boolean,
        oauthUser: String?,
        pipelineDialect: IPipelineDialect?,
        pipelineId: String,
        runEnvOsCheckParam: PipelineRunEnvOsCheckParam?
    ): Int {
        // #13602 收尾步骤先归位到elements末尾，后续校验与落库都按「收尾段连续排在主步骤之后」进行。
        // 放在校验最前面而不是各保存入口，是为了让模板校验等直接调用本方法的路径也一并覆盖。幂等，可重复调用。
        PostStepsNormalizer.normalize(model)
        var metaSize = 0
        // 检查流水线名称
        PipelineUtils.checkPipelineName(
            name = model.name,
            maxPipelineNameSize = pipelineCommonSettingConfig.maxPipelineNameSize
        )
        PipelineUtils.checkPipelineDescLength(
            desc = model.desc,
            maxPipelineNameSize = pipelineCommonSettingConfig.maxPipelineDescSize
        )
        // 检查流水线model是否过大
        val modelSize = JsonUtil.toJson(model, false).length
        if (modelSize > pipelineCommonSettingConfig.maxModelSize.toLong()) {
            throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_TOO_LARGE,
                params = arrayOf(pipelineCommonSettingConfig.maxModelSize.toString())
            )
        }
        val stages = model.stages
        // 判断stage数量是否超过系统限制
        if (stages.size > pipelineCommonSettingConfig.maxStageNum) {
            throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_COMPONENT_NUM_TOO_LARGE,
                params = arrayOf("", KEY_STAGE, pipelineCommonSettingConfig.maxStageNum.toString())
            )
        }

        val trigger = stages.getOrNull(0)
            ?: throw ErrorCodeException(errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_NEED_JOB)
        // 检查触发容器
        val paramsMap = checkTriggerContainer(
            trigger = trigger,
            supportChineseVarName = pipelineDialect?.supportChineseVarName(),
            isTemplate = isTemplate
        )
        val contextMap = PipelineVarUtil.fillVariableMap(paramsMap.mapValues { it.value.defaultValue.toString() })
        val elementCnt = mutableMapOf<String, Int>()
        val containerCnt = mutableMapOf<String, Int>()
        val lastPosition = model.stages.size - 1
        val elementHolders = mutableMapOf<String, MutableList<ElementHolder>>()

        model.stages.forEachIndexed { nowPosition, stage ->
            val containers = stage.containers
            // 判断stage下container数量是否超过系统限制
            if (containers.size > stageCommonSettingConfig.maxJobNum) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_COMPONENT_NUM_TOO_LARGE,
                    params = arrayOf(
                        stage.name ?: "stage_$nowPosition",
                        KEY_JOB,
                        stageCommonSettingConfig.maxJobNum.toString()
                    )
                )
            }
            if (containers.isEmpty()) {
                throw ErrorCodeException(errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_NEED_JOB)
            }

            if (stage.finally) { // finallyStage只能存在于最后一个
                if (nowPosition < lastPosition) {
                    throw ErrorCodeException(errorCode = ProcessMessageCode.ERROR_FINALLY_STAGE)
                }
            }

            // #4531 检查stage审核组配置是否符合要求
            stage.checkStageReviewers()
            val stageControlOption = stage.stageControlOption
            if (stageControlOption?.runCondition == StageRunCondition.CUSTOM_CONDITION_MATCH) {
                val length = stageControlOption.customCondition?.length ?: 0
                if (length > PIPELINE_CONDITION_EXPRESSION_LENGTH_MAX) throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_PIPELINE_CONDITION_EXPRESSION_TOO_LONG,
                    params = arrayOf(
                        stage.name ?: stage.id.toString(),
                        PIPELINE_CONDITION_EXPRESSION_LENGTH_MAX.toString()
                    )
                )
            }

            val atomVersions = mutableSetOf<StoreVersion>()
            val atomCheckParams = mutableListOf<AtomUtils.AtomCheckParam>()

            metaSize += stage.checkJob(
                containerCnt = containerCnt,
                elementCnt = elementCnt,
                atomVersions = atomVersions,
                contextMap = contextMap,
                atomCheckParams = atomCheckParams,
                elementHolders = elementHolders,
                stageIndex = nowPosition
            )
            if (!projectId.isNullOrEmpty() && atomVersions.isNotEmpty()) {
                AtomUtils.checkModelAtoms(
                    projectCode = projectId,
                    atomVersions = atomVersions,
                    atomCheckParams = atomCheckParams,
                    inputTypeConfigMap = AtomUtils.getInputTypeConfigMap(taskCommonSettingConfig),
                    client = client,
                    runEnvOsCheckParam = runEnvOsCheckParam
                )
            }
            DependOnUtils.checkRepeatedJobId(stage)
        }

        val param = ElementBatchCheckParam(
            projectId = projectId,
            pipelineId = pipelineId,
            userId = userId,
            contextMap = contextMap,
            isTemplate = isTemplate,
            oauthUser = oauthUser
        )
        batchCheckElement(param = param, elementHolders = elementHolders)

        return metaSize
    }

    override fun checkSettingIntegrity(setting: PipelineSetting, projectId: String?) {
        setting.successSubscriptionList?.checkSubscriptionList()
        setting.failSubscriptionList?.checkSubscriptionList()
        setting.cancelSubscriptionList?.checkSubscriptionList()
        setting.publishSubscriptionList?.checkSubscriptionList()
        setting.checkParam()
    }

    private fun List<Subscription>.checkSubscriptionList() {
        this.forEach { subscription ->
            // #8161 历史数据可能存在没有加通知类型的情况，暂时不加检查
            //
//            if (subscription.types.isEmpty()) {
//                throw ErrorCodeException(
//                    errorCode = ERROR_INCORRECT_NOTIFICATION_TYPE
//                )
//            }
            if (subscription.types.isNotEmpty() && subscription.content.isBlank()) {
                throw ErrorCodeException(
                    errorCode = ERROR_INCORRECT_NOTIFICATION_MESSAGE_CONTENT
                )
            }
        }
    }

    private fun Stage.checkStageReviewers() {
        if (checkIn?.manualTrigger != true) {
            return
        }
        resetBuildOption()
        if (checkIn?.reviewGroups.isNullOrEmpty()) {
            throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_PIPELINE_STAGE_NO_REVIEW_GROUP,
                params = arrayOf(name ?: id ?: "")
            )
        }
        checkIn?.reviewGroups?.forEach { group ->
            if (group.reviewers.isEmpty() && group.groups.isEmpty()) throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_PIPELINE_STAGE_REVIEW_GROUP_NO_USER,
                params = arrayOf(name!!, group.name)
            )
        }
        PipelineUtils.checkStageReviewParam(checkIn?.reviewParams)

        checkIn?.timeout = if (checkIn?.timeout in 1..(Timeout.DEFAULT_STAGE_TIMEOUT_HOURS * 30)) {
            checkIn?.timeout
        } else {
            Timeout.DEFAULT_STAGE_TIMEOUT_HOURS
        }
    }

    private fun Stage.checkJob(
        containerCnt: MutableMap<String, Int>,
        elementCnt: MutableMap<String, Int>,
        atomVersions: MutableSet<StoreVersion>,
        contextMap: Map<String, String>,
        atomCheckParams: MutableList<AtomUtils.AtomCheckParam>,
        elementHolders: MutableMap<String, MutableList<ElementHolder>>,
        stageIndex: Int
    ): Int /* MetaSize*/ {
        var metaSize = 0
        containers.forEachIndexed { containerIndex, container ->

            checkMutexGroup(container = container, contextMap = contextMap)

            checkJobCondition(container = container, finallyStage = finally, contextMap = contextMap)

            // 判断job下task数量是否超过系统限制
            metaSize += container.elements.size
            if (container.elements.size > jobCommonSettingConfig.maxTaskNum) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_COMPONENT_NUM_TOO_LARGE,
                    params = arrayOf(container.name, KEY_TASK, jobCommonSettingConfig.maxTaskNum.toString())
                )
            }
            checkJobPostSteps(container)
            val cCnt = containerCnt.computeIfPresent(container.getClassType()) { _, oldValue -> oldValue + 1 }
                ?: containerCnt.computeIfAbsent(container.getClassType()) { 1 } // 第一次时出现1次
            ContainerBizRegistrar.getPlugin(container)?.check(container, cCnt)
            Preconditions.checkTrue(
                condition = container.elements.isNotEmpty(),
                exception = ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_EMPTY_JOB, params = arrayOf(name!!, container.name)
                )
            )

            // 检查 jobId 不超过 128 位，以及使用了包含jobId功能的不能为空
            if (!container.jobId.isNullOrBlank() && container.jobId!!.length > 128) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_PIPELINE_JOB_ID_FORMAT,
                    params = arrayOf((container.id ?: ""), "128")
                )
            }
            if (container is VMBuildContainer) {
                checkJobControlNodeConcurrency(container)
            }

            container.elements.forEachIndexed { elementIndex, element ->
                container.checkElement(
                    stage = this,
                    element = element,
                    elementCnt = elementCnt,
                    atomVersions = atomVersions,
                    atomCheckParams = atomCheckParams,
                    contextMap = contextMap,
                    elementHolders = elementHolders,
                    stageIndex = stageIndex,
                    containerIndex = containerIndex,
                    elementIndex = elementIndex
                )
            }
        }
        return metaSize + containers.size
    }

    /**
     * #13602 校验Job收尾步骤(post-steps)。
     *
     * 顺序不在这里校验：[com.tencent.devops.common.pipeline.utils.PostStepsNormalizer]已在校验入口
     * 把收尾步骤归位到[Container.elements]末尾，编排顺序错乱会被自愈而不是报错。
     *
     * 1. 触发器容器没有主步骤终态可言，不允许配置收尾步骤；
     * 2. 收尾步骤数量单独设限，同时仍计入Job的总步数配额；
     * 3. 收尾步骤运行时Job结论已定，此时再挂起会拖住已终态Job的资源释放，故禁用挂起类插件；
     * 4. 运行时机[ElementAdditionalOptions.runWhen]多选至少选一项，保存时去重并按规范顺序排列；
     * 5. 收尾步骤只认 runWhen，主步骤的运行意图字段在这里清掉，免得残值落库后又被主步骤的保存期校验拦下。
     */
    private fun checkJobPostSteps(container: Container) {
        val postSteps = container.fetchPostSteps()
        if (postSteps.isEmpty()) {
            return
        }
        if (container is TriggerContainer) {
            throw ErrorCodeException(errorCode = ProcessMessageCode.ERROR_PIPELINE_JOB_POST_STEP_ON_TRIGGER)
        }
        if (postSteps.size > jobCommonSettingConfig.maxPostTaskNum) {
            throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_COMPONENT_NUM_TOO_LARGE,
                params = arrayOf(container.name, KEY_POST_TASK, jobCommonSettingConfig.maxPostTaskNum.toString())
            )
        }
        val forbiddenAtoms = jobCommonSettingConfig.postStepForbiddenAtoms
            .split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        postSteps.forEach { element ->
            if (element.isSuspendingInPostStep(forbiddenAtoms)) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_PIPELINE_JOB_POST_STEP_UNSUPPORTED_ATOM,
                    params = arrayOf(container.name, element.name)
                )
            }
            element.additionalOptions?.takeIf { it.elementPostInfo == null }?.let {
                it.normalizeRunWhen(container.name, element.name)
                it.clearMainStepIntent()
            }
        }
    }

    private fun ElementAdditionalOptions.clearMainStepIntent() {
        runCondition = null
        fromStepIds = null
        preFailureSkippedAs = null
        onCancel = null
        ifExpression = null
    }

    private fun ElementAdditionalOptions.normalizeRunWhen(containerName: String, elementName: String) {
        val current = runWhen ?: return
        if (current.isEmpty()) {
            throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_PIPELINE_JOB_POST_STEP_RUN_WHEN_EMPTY,
                params = arrayOf(containerName, elementName)
            )
        }
        runWhen = JobPostRunWhen.normalize(current)
    }

    /** 会把已终态的Job重新挂起的插件与流程控制配置 */
    private fun Element.isSuspendingInPostStep(forbiddenAtoms: Set<String>) =
        this is ManualReviewUserTaskElement || // 人工审核
            this is QualityGateInElement || this is QualityGateOutElement || // 质量红线卡点（审核态会挂起）
            additionalOptions?.pauseBeforeExec == true || // 前置暂停
            getAtomCode() in forbiddenAtoms // 定时等待等按atomCode配置的挂起类插件

    private fun Container.checkElement(
        stage: Stage,
        element: Element,
        elementCnt: MutableMap<String, Int>,
        atomVersions: MutableSet<StoreVersion>,
        atomCheckParams: MutableList<AtomUtils.AtomCheckParam>,
        contextMap: Map<String, String>,
        elementHolders: MutableMap<String, MutableList<ElementHolder>>,
        stageIndex: Int,
        containerIndex: Int,
        elementIndex: Int
    ) {
        // 触发器Container的插件只做服务范围(创作流/流水线)校验
        if (this is TriggerContainer) {
            addAtomInputDataInfo(
                e = element,
                atomVersions = atomVersions,
                atomCheckParams = atomCheckParams,
                containerEnvType = AtomUtils.AtomContainerEnvType.UNKNOWN,
                stageName = stage.name ?: stage.id ?: "",
                jobName = this.name,
                jobRunEnvOs = null
            )
            return
        }
        val eCnt = elementCnt.computeIfPresent(element.getAtomCode()) { _, oldValue -> oldValue + 1 }
            ?: elementCnt.computeIfAbsent(element.getAtomCode()) { 1 } // 第一次时出现1次
        elementHolders.getOrPut(element.getAtomCode()) { mutableListOf() }.add(
            ElementHolder(
                stage = stage,
                container = this,
                element = element,
                stageIndex = stageIndex,
                containerIndex = containerIndex,
                elementIndex = elementIndex
            )
        )
        ElementBizRegistrar.getPlugin(element)?.check(element = element, appearedCnt = eCnt)
        // 被禁用的 Stage / Job 运行时不会被调度，故保存时跳过其构建环境匹配校验(置为 UNKNOWN)，
        // 保证保存校验不严于运行时，避免禁用节点中的历史插件阻断保存；服务范围/参数校验仍照常执行。
        val containerEnvType = if (stage.stageEnabled() && containerEnabled()) {
            AtomUtils.resolveContainerEnvType(this)
        } else {
            AtomUtils.AtomContainerEnvType.UNKNOWN
        }
        addAtomInputDataInfo(
            e = element,
            atomVersions = atomVersions,
            atomCheckParams = atomCheckParams,
            containerEnvType = containerEnvType,
            stageName = stage.name ?: stage.id ?: "",
            jobName = this.name,
            // 该 Job 声明的构建环境操作系统，用于校验其中的插件是否适用；无从确定唯一系统时为空
            jobRunEnvOs = AtomUtils.resolveJobRunEnvOs(this)
        )

        checkElementTimeoutVar(container = this, element = element, contextMap = contextMap)

        val elementControlOption = element.additionalOptions
        if (elementControlOption?.runCondition == RunCondition.CUSTOM_CONDITION_MATCH) {
            checkConditionExpression(element, elementControlOption.customCondition)
        }
        // 与意图同现的附加表达式（`when` + `if`）走的是同一个求值器，校验口径必须一致，
        // 否则它会成为绕过长度与语法校验的后门
        checkConditionExpression(element, elementControlOption?.ifExpression)
        checkRunIntentFrom(container = this, element = element, elementIndex = elementIndex)
    }

    private fun checkConditionExpression(element: Element, expression: String?) {
        if (expression.isNullOrBlank()) {
            return
        }
        if (expression.length > PIPELINE_CONDITION_EXPRESSION_LENGTH_MAX) throw ErrorCodeException(
            errorCode = ProcessMessageCode.ERROR_PIPELINE_CONDITION_EXPRESSION_TOO_LONG,
            params = arrayOf(element.name, PIPELINE_CONDITION_EXPRESSION_LENGTH_MAX.toString())
        )
        checkStepConditionSyntax(element, expression)
    }

    /**
     * `when.from` 只能引用同一个 Job 内、排在本步骤之前、且声明了 ID 的步骤。
     * 引用不存在的 ID 在运行期会静默退化成「没有一个前序失败」，必须在保存期挡住。
     */
    private fun checkRunIntentFrom(container: Container, element: Element, elementIndex: Int) {
        val from = element.additionalOptions?.fromStepIds?.filter { it.isNotBlank() } ?: return
        if (from.isEmpty()) {
            return
        }
        val reachable = container.elements.take(elementIndex).mapNotNull { it.stepId }.toSet()
        val missing = from.filterNot { it in reachable }
        if (missing.isNotEmpty()) throw ErrorCodeException(
            errorCode = ProcessMessageCode.ERROR_STEP_WHEN_FROM_NOT_FOUND,
            params = arrayOf(element.name, missing.joinToString(", "))
        )
    }

    /**
     * 拦下在运行期必然求值失败、而失败又会被 ControlUtils 静默吞成「跳过」的条件写法，
     * 好过让用户的条件静悄悄永不成立。判定口径见 [StepConditionSyntaxChecker]。
     *
     * 只作用于步骤级：Stage 条件走的是 EvalExpress，它会主动剥掉 `${{ }}`，口径与这里不同。
     */
    private fun checkStepConditionSyntax(element: Element, expression: String?) {
        val violation = StepConditionSyntaxChecker.check(expression) ?: return
        throw ErrorCodeException(
            errorCode = ProcessMessageCode.ERROR_STEP_CONDITION_UNSUPPORTED_SYNTAX,
            params = arrayOf(element.name, violation.origin, violation.suggestion)
        )
    }

    /**
     * 批量校验插件合法性
     *
     * 当需要把同一类插件的合法性校验结果都抛出，如校验是否有子流水线的执行权限时
     */
    private fun batchCheckElement(
        param: ElementBatchCheckParam,
        elementHolders: MutableMap<String, MutableList<ElementHolder>>
    ) {
        elementHolders.forEach { (atomCode, elements) ->
            elementBizPluginServices.filter { it.supportAtomCode(atomCode) }.forEach {
                it.batchCheck(elements = elements, param = param)
            }
        }
    }

    override fun checkElementTimeoutVar(container: Container, element: Element, contextMap: Map<String, String>) {
        // 保存时将旧customEnv赋值给新的上一级customEnv
        val oldCustomEnv = element.additionalOptions?.customEnv?.filter {
            !(it.key == "param1" && it.value == "")
        }
        if (!oldCustomEnv.isNullOrEmpty()) {
            element.customEnv = (element.customEnv ?: emptyList()).plus(oldCustomEnv)
        }
        element.additionalOptions?.customEnv = null
        if (!element.additionalOptions?.timeoutVar.isNullOrBlank()) {
            val obj = Timeout.decTimeout(timeoutVar = element.additionalOptions?.timeoutVar, contextMap = contextMap)
            if (obj.change && obj.replaceByVar) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_TASK_TIME_OUT_PARAM_VAR,
                    params = arrayOf(
                        container.name, // Job名称
                        element.name, // 插件名称
                        element.additionalOptions!!.timeoutVar!!, // 互斥组超时配置项的变量字符串
                        obj.beforeChangeStr!!, // 变量替换后的值
                        Timeout.MAX_MINUTES.toString() // 合理的最大值
                    )
                )
            }
            element.additionalOptions?.timeout = obj.minutes.toLong()
        } else { // 历史0值兼容
            element.additionalOptions?.timeoutVar = element.additionalOptions?.timeout.toString()
            val obj = Timeout.decTimeout(timeoutVar = element.additionalOptions?.timeoutVar, contextMap = contextMap)

            if (obj.change) {
                element.additionalOptions?.timeoutVar = obj.minutes.toString()
                element.additionalOptions?.timeout = obj.minutes.toLong()
                logger.info(
                    "BKSystemMonitor|[${contextMap[PROJECT_NAME]}]|[${contextMap[PIPELINE_ID]}]" +
                            "|bad timeout: ${obj.beforeChangeStr}"
                )
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun addAtomInputDataInfo(
        e: Element,
        atomVersions: MutableSet<StoreVersion>,
        atomCheckParams: MutableList<AtomUtils.AtomCheckParam>,
        containerEnvType: AtomUtils.AtomContainerEnvType,
        stageName: String,
        jobName: String,
        jobRunEnvOs: OS?
    ) {
        var version = e.version
        if (version.isBlank()) {
            version = "1.*"
        }
        val atomCode = e.getAtomCode()
        atomVersions.add(
            StoreVersion(
                storeCode = atomCode,
                storeName = e.name,
                version = version,
                historyFlag = AtomUtils.isHisAtomElement(e)
            )
        )
        // 获取插件的输入参数
        val atomInputDataMap = when (e) {
            is MarketBuildAtomElement -> {
                e.data[KEY_INPUT]
            }

            is MarketBuildLessAtomElement -> {
                e.data[KEY_INPUT]
            }

            is MarketEventAtomElement -> {
                e.data[KEY_INPUT]
            }

            else -> {
                // 获取老插件的输入参数
                val baseFields = Element::class.java.declaredFields.filter { it.name != "Companion" }
                val filterFieldNames = baseFields.map { it.name }.toMutableSet()
                filterFieldNames.addAll(
                    setOf(
                        "@type",
                        "classType",
                        "elementEnable",
                        "atomCode",
                        "taskAtom"
                    )
                )
                JsonUtil.toMap(e).filter { it.key !in filterFieldNames }
            }
        } as? Map<String, Any?>
        if (atomInputDataMap != null) {
            atomCheckParams.add(
                AtomUtils.AtomCheckParam(
                    storeParam = StoreParam(
                        storeCode = atomCode,
                        storeName = e.name,
                        version = version,
                        inputParam = atomInputDataMap
                    ),
                    containerEnvType = containerEnvType,
                    stageName = stageName,
                    jobName = jobName,
                    jobRunEnvOs = jobRunEnvOs
                )
            )
        }
    }

    open fun checkTriggerContainer(
        trigger: Stage,
        supportChineseVarName: Boolean?,
        isTemplate: Boolean = false
    ): Map<String /* 流水线变量名 */, BuildFormProperty> {
        if (trigger.containers.size != 1) {
            logger.warn("The trigger stage contain more than one container (${trigger.containers.size})")
            throw ErrorCodeException(
                errorCode = ProcessMessageCode.ONLY_ONE_TRIGGER_JOB_IN_PIPELINE
            )
        }
        val triggerContainer = (trigger.containers.getOrNull(0) ?: throw ErrorCodeException(
            errorCode = ProcessMessageCode.ERROR_PIPELINE_MODEL_NEED_JOB
        )) as TriggerContainer
        checkParamDefaultValueLength(triggerContainer)
        return PipelineUtils.checkPipelineParams(
            params = triggerContainer.params,
            supportChineseVarName = supportChineseVarName,
            isTemplate = isTemplate
        )
    }

    /**
     * 校验启动参数（params / templateParams）的默认值长度，
     * 阈值复用运行期主表上限 [PIPELINE_VARIABLES_STRING_LENGTH_MAX]，
     * 保证"保存时通过校验的默认值，启动后写入 VAR 主表不会溢出"。
     */
    private fun checkParamDefaultValueLength(triggerContainer: TriggerContainer) {
        if (!pipelineVarOverflowConfig.startParamDefaultValueCheckEnabled) return
        val maxLength = PIPELINE_VARIABLES_STRING_LENGTH_MAX
        val allParams = triggerContainer.params + (triggerContainer.templateParams ?: emptyList())
        allParams.forEach { param ->
            val length = param.defaultValue.toString().length
            if (length > maxLength) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_START_PARAM_DEFAULT_VALUE_OVERSIZE,
                    params = arrayOf(param.id, length.toString(), maxLength.toString())
                )
            }
        }
    }

    companion object {
        private val logger = LoggerFactory.getLogger(DefaultModelCheckPlugin::class.java)
    }

    /**
     * When edit the pipeline, it needs to check if the element delete
     */
    private fun Model.elementExist(originElement: Element): Boolean {
        stages.forEach { s ->
            s.containers.forEach { c ->
                if (loopFind(c.elements, originElement)) {
                    return true
                }
            }
        }
        return false
    }

    private fun loopFind(elements: List<Element>, originElement: Element): Boolean {
        elements.forEach { e ->
            if (e.stepId?.let { it == originElement.stepId } == true || e.id == originElement.id) {
                return true
            }
        }
        return false
    }

    override fun beforeDeleteElementInExistsModel(
        existModel: Model,
        sourceModel: Model?,
        param: BeforeDeleteParam
    ) {
        existModel.stages.forEach { s ->
            s.containers.forEach { c ->
                c.elements.forEach { e ->
                    deletePrepare(sourceModel, e, param)
                }
            }
        }
    }

    private fun deletePrepare(sourceModel: Model?, originElement: Element, param: BeforeDeleteParam) {
        if (sourceModel == null || !sourceModel.elementExist(originElement)) {
            logger.info("The element(${originElement.name}/${originElement.id}) is delete")
            ElementBizRegistrar.getPlugin(originElement)?.beforeDelete(originElement, param)
        } else {
            logger.info("The element(${originElement.name}/${originElement.id}) is not delete")
        }
    }

    override fun clearUpModel(model: Model) {
        model.stages.forEach { s ->
            s.containers.forEach { c ->
                c.elements.forEach { e ->
                    e.cleanUp()
                }
            }
        }
    }

    override fun checkMutexGroup(container: Container, contextMap: Map<String, String>) {

        val mutexGroup = when (container) {
            is VMBuildContainer -> container.mutexGroup
            is NormalContainer -> container.mutexGroup
            else -> return
        }

        if (mutexGroup != null) {
            val obj = Timeout.decTimeout(timeoutVar = mutexGroup.timeoutVar, contextMap = contextMap)
            if (obj.change && obj.replaceByVar) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_JOB_MUTEX_TIME_OUT_PARAM_VAR,
                    params = arrayOf(
                        container.name, // job名称
                        mutexGroup.mutexGroupName!!, // 互斥组名称
                        mutexGroup.timeoutVar!!, // 互斥组超时配置项的变量字符串
                        obj.beforeChangeStr!!, // 变量替换后的值
                        Timeout.MAX_MINUTES.toString() // 合理的最大值
                    )
                )
            }
            mutexGroup.timeout = obj.minutes
        }
    }

    override fun checkJobCondition(container: Container, finallyStage: Boolean, contextMap: Map<String, String>) {

        val jobControlOption = when (container) {
            is VMBuildContainer -> container.jobControlOption
            is NormalContainer -> container.jobControlOption
            else -> null
        }

        if (jobControlOption?.runCondition == null) {
            return
        }

        if (jobControlOption.runCondition == JobRunCondition.CUSTOM_CONDITION_MATCH) {
            val length = jobControlOption.customCondition?.length ?: 0
            if (length > PIPELINE_CONDITION_EXPRESSION_LENGTH_MAX) throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_PIPELINE_CONDITION_EXPRESSION_TOO_LONG,
                params = arrayOf(container.name, PIPELINE_CONDITION_EXPRESSION_LENGTH_MAX.toString())
            )
        }

        // 非finallyStage下不允许有finallyStageJobRunConditionSet下的条件
        if (finallyStage) {
            if (!finallyStageJobRunConditionSet.contains(jobControlOption.runCondition)) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_FINALLY_STAGE_JOB_CONDITION,
                    params = arrayOf(container.name, jobControlOption.runCondition.name)
                )
            }
        } else if (!normalStageJobRunConditionSet.contains(jobControlOption.runCondition)) {
            throw ErrorCodeException(
                errorCode = ProcessMessageCode.ERROR_NORMAL_STAGE_JOB_CONDITION,
                params = arrayOf(container.name, jobControlOption.runCondition.name)
            )
        } else if (customVarJobRunConditionSet.contains(jobControlOption.runCondition)) {
            if (jobControlOption.customVariables.isNullOrEmpty()) {
                throw ErrorCodeException(errorCode = ProcessMessageCode.ERROR_NO_PARAM_IN_JOB_CONDITION)
            }
        }

        if (!jobControlOption.timeoutVar.isNullOrBlank()) {
            val obj = Timeout.decTimeout(timeoutVar = jobControlOption.timeoutVar, contextMap = contextMap)
            if (obj.change && obj.replaceByVar) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_JOB_TIME_OUT_PARAM_VAR,
                    params = arrayOf(
                        container.name, // Job名称
                        jobControlOption.timeoutVar!!, // 超时配置项的变量字符串
                        obj.beforeChangeStr!!, // 变量替换后的值
                        Timeout.MAX_MINUTES.toString() // 合理的最大值
                    )
                )
            }
            jobControlOption.timeout = obj.minutes
        } else { // 历史0值兼容
            jobControlOption.timeoutVar = jobControlOption.timeout.toString()
            val obj = Timeout.decTimeout(timeoutVar = jobControlOption.timeoutVar, contextMap = contextMap)
            if (obj.change) {
                jobControlOption.timeoutVar = obj.minutes.toString()
                jobControlOption.timeout = obj.minutes
                logger.info(
                    "BKSystemMonitor|[${contextMap[PROJECT_NAME]}]|[${contextMap[PIPELINE_ID]}]" +
                            "|bad timeout: ${obj.beforeChangeStr}"
                )
            }
        }
    }

    private fun checkJobControlNodeConcurrency(container: VMBuildContainer) {
        val c = container.jobControlOption ?: return
        if (c.allNodeConcurrency != null || c.singleNodeConcurrency != null) {
            if (container.jobId.isNullOrBlank()) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_PIPELINE_JOB_ID_FORMAT,
                    params = arrayOf((container.id ?: ""), "128")
                )
            }
            if ((c.allNodeConcurrency != null &&
                        (c.allNodeConcurrency!! <= 0 || c.allNodeConcurrency!! > 1000)) ||
                (c.singleNodeConcurrency != null &&
                        (c.singleNodeConcurrency!! <= 0 || c.singleNodeConcurrency!! > 1000))
            ) {
                throw ErrorCodeException(
                    errorCode = ProcessMessageCode.ERROR_PIPELINE_JOB_CONTROL_NODECURR,
                    params = arrayOf(container.id ?: "")
                )
            }
        }
    }

    private val finallyStageJobRunConditionSet = setOf(
        JobRunCondition.PREVIOUS_STAGE_CANCEL,
        JobRunCondition.PREVIOUS_STAGE_FAILED,
        JobRunCondition.PREVIOUS_STAGE_SUCCESS,
        JobRunCondition.STAGE_RUNNING
    )

    private val normalStageJobRunConditionSet = setOf(
        JobRunCondition.CUSTOM_CONDITION_MATCH,
        JobRunCondition.CUSTOM_VARIABLE_MATCH,
        JobRunCondition.CUSTOM_VARIABLE_MATCH_NOT_RUN,
        JobRunCondition.STAGE_RUNNING
    )

    private val customVarJobRunConditionSet = setOf(
        JobRunCondition.CUSTOM_VARIABLE_MATCH,
        JobRunCondition.CUSTOM_VARIABLE_MATCH_NOT_RUN
    )
}
