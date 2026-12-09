package com.tencent.devops.common.pipeline.pojo.element

import com.tencent.devops.common.pipeline.pojo.element.JobPostRunWhen.Companion.ALL
import com.tencent.devops.common.pipeline.pojo.element.JobPostRunWhen.ON_CANCEL
import com.tencent.devops.common.pipeline.pojo.element.JobPostRunWhen.ON_FAILURE
import com.tencent.devops.common.pipeline.pojo.element.JobPostRunWhen.ON_SUCCESS
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

class JobPostRunWhenTest {

    @Test
    fun `parse yaml`() {
        Assertions.assertEquals(ALL, JobPostRunWhen.parseYaml(null))
        Assertions.assertEquals(ALL, JobPostRunWhen.parseYaml(""))
        Assertions.assertEquals(ALL, JobPostRunWhen.parseYaml("always"))
        Assertions.assertEquals(listOf(ON_FAILURE), JobPostRunWhen.parseYaml(" Failure "))
        Assertions.assertEquals(
            listOf(ON_FAILURE, ON_CANCEL),
            JobPostRunWhen.parseYaml(listOf("cancel", "failure", "cancel"))
        )
        Assertions.assertEquals(ALL, JobPostRunWhen.parseYaml(listOf("success", "always")))
        // 非法取值一律返回null由调用方报错，不能静悄悄退化成「总是运行」
        listOf<Any>(
            "unknown",
            emptyList<String>(),
            listOf("failure", "unknown"),
            listOf("failure", ""),
            listOf("failure", 1),
            mapOf("status" to "failure"),
            1
        ).forEach {
            Assertions.assertNull(JobPostRunWhen.parseYaml(it), "parse $it")
        }
    }

    @Test
    fun `to yaml`() {
        Assertions.assertNull(JobPostRunWhen.toYaml(ALL))
        Assertions.assertNull(JobPostRunWhen.toYaml(null))
        Assertions.assertNull(JobPostRunWhen.toYaml(emptyList()))
        Assertions.assertEquals("cancel", JobPostRunWhen.toYaml(listOf(ON_CANCEL)))
        Assertions.assertEquals(listOf("success", "cancel"), JobPostRunWhen.toYaml(listOf(ON_CANCEL, ON_SUCCESS)))
    }

    /** 导入导出往返一致：任意非空组合导出后再解析回来不变 */
    @Test
    fun `yaml round trip`() {
        (1 until (1 shl ALL.size)).map { mask ->
            ALL.filterIndexed { index, _ -> mask and (1 shl index) != 0 }
        }.forEach { runWhen ->
            Assertions.assertEquals(runWhen, JobPostRunWhen.parseYaml(JobPostRunWhen.toYaml(runWhen)), "$runWhen")
        }
    }

    @Test
    fun `resolve and normalize`() {
        Assertions.assertEquals(ALL, JobPostRunWhen.resolve(null))
        Assertions.assertEquals(ALL, JobPostRunWhen.resolve(emptyList()))
        Assertions.assertEquals(listOf(ON_SUCCESS), JobPostRunWhen.resolve(listOf(ON_SUCCESS)))
        Assertions.assertEquals(
            listOf(ON_FAILURE, ON_CANCEL),
            JobPostRunWhen.normalize(listOf(ON_CANCEL, ON_FAILURE, ON_CANCEL))
        )
    }
}
