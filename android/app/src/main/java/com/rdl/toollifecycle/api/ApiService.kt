package com.rdl.toollifecycle.api

import com.rdl.toollifecycle.models.AuditCheckRequest
import com.rdl.toollifecycle.models.AuditCheckResponse
import com.rdl.toollifecycle.models.DeptToolsResponse
import com.rdl.toollifecycle.models.MasterSearchResponse
import com.rdl.toollifecycle.models.RfidItem
import com.rdl.toollifecycle.models.RfidScanRequest
import com.rdl.toollifecycle.models.RfidScanResponse
import com.rdl.toollifecycle.models.ScanHistoryItem
import com.rdl.toollifecycle.models.TypeCategoriesResponse
import com.rdl.toollifecycle.models.TypeNamesResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

interface ApiService {

    // Scan + log to DB
    @POST("rfid/scan")
    suspend fun rfidScan(@Body request: RfidScanRequest): Response<RfidScanResponse>

    // Lookup only — no DB insert
    @GET("rfid/epc/{tag}")
    suspend fun getRfidTag(@Path("tag") tag: String): Response<RfidLookupResponse>

    // Tool search by control number — GET /api/rfid/tool-search?controlNo=F1-0001
    @GET("rfid/tool-search")
    suspend fun toolSearch(@Query("controlNo") controlNo: String): Response<com.rdl.toollifecycle.models.ToolSearchResponse>

    // Legacy search — GET /api/rfid/search?q=XXX
    @GET("rfid/search")
    suspend fun searchTool(@Query("q") query: String): Response<RfidLookupResponse>

    // Live 3-step interchangeability lookup — no DB insert, no side effects.
    // GET /api/rfid/resolve?tags=E280...,E280...
    @GET("rfid/resolve")
    suspend fun resolveTags(@Query("tags") tags: String): Response<ResolveResponse>

    @GET("rfid/scan-history")
    suspend fun getScanHistory(@Query("limit") limit: Int = 100): Response<ScanHistoryResponse>

    @GET("rfid/departments")
    suspend fun getDepartments(): Response<DepartmentResponse>

    @GET("rfid/type-names")
    suspend fun getTypeNames(): Response<TypeNamesResponse>

    @GET("rfid/type-categories")
    suspend fun getTypeCategories(): Response<TypeCategoriesResponse>

    @GET("rfid/dept-tools")
    suspend fun getDeptTools(@Query("dept") dept: String): Response<DeptToolsResponse>

    @GET("rfid/master-search")
    suspend fun masterSearch(@Query("type") type: String): Response<MasterSearchResponse>

    // ─── Scan Session endpoints ────────────────────────────────────────────

    @POST("session/start")
    suspend fun startScanSession(@Body body: Map<String, String>): Response<StartSessionResponse>

    @POST("session/tags")
    suspend fun addSessionTag(@Body request: AddSessionTagRequest): Response<AddSessionTagResponse>

    @GET("session/active")
    suspend fun getActiveSession(): Response<ActiveSessionResponse>

    @POST("session/end")
    suspend fun endScanSession(): Response<EndSessionResponse>

    // ─── Auditing endpoint ─────────────────────────────────────────────────────

    @POST("rfid/audit-check")
    suspend fun auditCheck(@Body request: AuditCheckRequest): Response<AuditCheckResponse>

    // ─── Exclusion endpoints ───────────────────────────────────────────────────

    @GET("rfid/exclusions")
    suspend fun getExclusions(): Response<ExclusionListResponse>

    @POST("rfid/exclusions")
    suspend fun saveExclusions(@Body body: ExclusionSaveRequest): Response<ExclusionSaveResponse>

    @DELETE("rfid/exclusions/{epc}")
    suspend fun removeExclusion(@Path("epc") epc: String): Response<ExclusionSaveResponse>
}

data class DepartmentResponse(
    val success: Boolean,
    val count: Int,
    val data: List<String>
)

data class ScanHistoryResponse(
    val success: Boolean,
    val count: Int,
    val data: List<ScanHistoryItem>
)

data class RfidLookupResponse(
    val success: Boolean,
    val data: List<RfidItem>?
)

// ─── Resolve (live interchangeability lookup) models ───────────────────────

data class ResolveResponse(
    val success: Boolean,
    val found_count: Int,
    val total: Int,
    val data: List<ResolveItem>
)

data class ResolveItem(
    val rfid_tag: String,
    val status: String,               // "FOUND" | "NOT_IN_INTERCHANGEABILITY"
    val identity: ResolveIdentity?     // null when status != "FOUND"
)

data class ResolveIdentity(
    val controlNo: String?,
    val name: String?,
    val department: String?,
    val cycleName: String?,
    val color: String?,
    val status: String?,
    val category: String?
)

// ─── Scan Session models ───────────────────────────────────────────────────

data class SessionTagItem(
    val rfid_tag: String,
    val scanned_at: String
)

data class SessionInfo(
    val session_id: String,
    val session_name: String,
    val started_at: String,
    val status: String,
    val tags: List<SessionTagItem>
)

data class StartSessionResponse(
    val success: Boolean,
    val session: SessionInfo?
)

data class AddSessionTagRequest(
    val rfid_tag: String
)

data class AddSessionTagResponse(
    val success: Boolean,
    val duplicate: Boolean?,
    val tag: SessionTagItem?,
    val total_count: Int?
)

data class ActiveSessionResponse(
    val success: Boolean,
    val session: SessionInfo?
)

data class EndSessionResponse(
    val success: Boolean,
    val session: SessionInfo?
)

// ─── Exclusion models ──────────────────────────────────────────────────────────

data class ExclusionItem(
    val rfid_tag: String,
    val added_at: String?
)

data class ExclusionListResponse(
    val success: Boolean,
    val count: Int,
    val data: List<ExclusionItem>
)

data class ExclusionSaveRequest(
    val rfid_tags: List<String>
)

data class ExclusionSaveResponse(
    val success: Boolean,
    val message: String,
    val count: Int = 0
)
