package com.example.callog.domain.model

import com.example.callog.data.local.entity.LeadConsultationEntity
import com.example.callog.data.local.entity.LeadMasterEntity
import com.example.callog.data.local.entity.LeadNoteEntity
import com.example.callog.data.local.entity.LeadRequirementEntity
import com.example.callog.data.local.entity.LeadSourceEntity
import com.example.callog.data.local.entity.LeadStageEntity
import com.example.callog.data.local.entity.LeadStatusEntity
import com.example.callog.data.local.entity.LeadTaskEntity
import com.example.callog.data.local.entity.NextActionEntity
import com.example.callog.data.local.entity.TeamMemberEntity

data class CrmLookups(
    val stages: List<LeadStageEntity> = emptyList(),
    val statuses: List<LeadStatusEntity> = emptyList(),
    val teamMembers: List<TeamMemberEntity> = emptyList(),
    val nextActions: List<NextActionEntity> = emptyList(),
    val leadSources: List<LeadSourceEntity> = emptyList()
)

data class LeadMasterSummary(
    val lead: LeadMasterEntity,
    val stageName: String? = null,
    val stageKind: String = "pipeline",
    val statusName: String? = null,
    val salesOwnerName: String? = null,
    val presalesOwnerName: String? = null,
    val nextActionName: String? = null,
    val sourceName: String? = null
)

data class LeadMasterProfile(
    val lead: LeadMasterEntity,
    val stageName: String? = null,
    val stageKind: String = "pipeline",
    val statusName: String? = null,
    val salesOwnerName: String? = null,
    val presalesOwnerName: String? = null,
    val nextActionName: String? = null,
    val sourceName: String? = null,
    val tasks: List<LeadTaskEntity> = emptyList(),
    val notes: List<LeadNoteEntity> = emptyList(),
    val consultations: List<LeadConsultationEntity> = emptyList(),
    val requirement: LeadRequirementEntity? = null
)

data class LeadTaskWithLead(
    val task: LeadTaskEntity,
    val leadName: String? = null,
    val leadPhone: String? = null,
    val assigneeName: String? = null
)

data class LeadConsultationWithLead(
    val consultation: LeadConsultationEntity,
    val leadName: String? = null,
    val leadPhone: String? = null,
    val consultantName: String? = null
)
