package com.browntowndev.enclave.core.ui.component.assignment

import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AssignmentModelTypeUiMapperTest {
    @Test
    fun `domain DEFAULT FAST and THINKING map to UI DEFAULT`() {
        assertEquals(AssignmentModelTypeUi.DEFAULT, ModelType.DEFAULT.toAssignmentUi())
        assertEquals(AssignmentModelTypeUi.DEFAULT, ModelType.FAST.toAssignmentUi())
        assertEquals(AssignmentModelTypeUi.DEFAULT, ModelType.THINKING.toAssignmentUi())
    }

    @Test
    fun `UI DEFAULT maps back to domain DEFAULT`() {
        assertEquals(ModelType.DEFAULT, AssignmentModelTypeUi.DEFAULT.toDomain())
    }
}
