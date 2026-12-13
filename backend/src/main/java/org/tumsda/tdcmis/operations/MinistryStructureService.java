package org.tumsda.tdcmis.operations;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MinistryStructureService {
    private final JdbcTemplate jdbcTemplate;

    public MinistryStructureService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public OrgTreeResponse tree(AppPrincipal principal) {
        List<OrgUnitRow> rawUnits = jdbcTemplate.query("""
                SELECT u.id, u.name, u.unit_type, u.parent_id, u.description, u.color_token, u.active, u.created_at,
                       (SELECT COUNT(*) FROM ministry_members mm WHERE mm.church_id = u.church_id AND mm.ministry_id = u.id) AS member_count
                FROM org_units u
                WHERE u.church_id = ? AND u.active = TRUE
                ORDER BY FIELD(u.unit_type, 'CHURCH', 'BOARD', 'DEPARTMENT', 'MINISTRY', 'TEAM'), u.name
                """, (rs, i) -> new OrgUnitRow(
                rs.getString("id"),
                rs.getString("name"),
                UnitType.valueOf(rs.getString("unit_type")),
                rs.getString("parent_id"),
                rs.getString("description"),
                rs.getString("color_token"),
                rs.getBoolean("active"),
                rs.getLong("member_count"),
                rs.getTimestamp("created_at").toInstant()
        ), principal.churchId());

        List<OrgPositionRow> rawPositions = jdbcTemplate.query("""
                SELECT p.id, p.org_unit_id, p.title, p.is_leader, p.nominating_required, p.term_months, p.active
                FROM org_positions p
                JOIN org_units u ON u.church_id = p.church_id AND u.id = p.org_unit_id
                WHERE p.church_id = ? AND p.active = TRUE AND u.active = TRUE
                ORDER BY p.is_leader DESC, p.title
                """, (rs, i) -> new OrgPositionRow(
                rs.getString("id"),
                rs.getString("org_unit_id"),
                rs.getString("title"),
                rs.getBoolean("is_leader"),
                rs.getBoolean("nominating_required"),
                rs.getInt("term_months"),
                rs.getBoolean("active")
        ), principal.churchId());

        List<OrgAssignmentRow> rawAssignments = jdbcTemplate.query("""
                SELECT a.id, a.position_id, p.org_unit_id, u.name AS unit_name, p.title AS position_title, p.is_leader,
                       a.person_id, pe.first_name, pe.middle_name, pe.last_name, pe.graduation_date,
                       a.term_start, a.term_end, a.status, a.handover_notes, a.handed_over_at, a.created_at
                FROM org_assignments a
                JOIN org_positions p ON p.church_id = a.church_id AND p.id = a.position_id
                JOIN org_units u ON u.church_id = p.church_id AND u.id = p.org_unit_id
                JOIN people pe ON pe.church_id = a.church_id AND pe.id = a.person_id
                WHERE a.church_id = ? AND u.active = TRUE
                ORDER BY FIELD(a.status, 'ACTIVE', 'NOMINATED', 'HANDED_OVER', 'ENDED'), a.term_start DESC
                """, (rs, i) -> new OrgAssignmentRow(
                rs.getString("id"),
                rs.getString("position_id"),
                rs.getString("org_unit_id"),
                rs.getString("unit_name"),
                rs.getString("position_title"),
                rs.getBoolean("is_leader"),
                rs.getString("person_id"),
                joinName(rs.getString("first_name"), rs.getString("middle_name"), rs.getString("last_name")),
                rs.getDate("graduation_date") == null ? null : rs.getDate("graduation_date").toLocalDate(),
                rs.getDate("term_start").toLocalDate(),
                rs.getDate("term_end") == null ? null : rs.getDate("term_end").toLocalDate(),
                rs.getString("status"),
                rs.getString("handover_notes"),
                rs.getTimestamp("handed_over_at") == null ? null : rs.getTimestamp("handed_over_at").toInstant(),
                rs.getTimestamp("created_at").toInstant()
        ), principal.churchId());

        Map<String, Integer> activeRolesPerPerson = new HashMap<>();
        Set<String> filledPositions = new HashSet<>();
        for (OrgAssignmentRow a : rawAssignments) {
            if ("ACTIVE".equals(a.status())) {
                activeRolesPerPerson.merge(a.personId(), 1, Integer::sum);
                filledPositions.add(a.positionId());
            }
        }

        LocalDate today = LocalDate.now();
        List<OrgAssignmentView> assignments = new ArrayList<>(rawAssignments.size());
        int expiring14Count = 0;
        int expiring60Count = 0;
        int graduatingCount = 0;
        int multiRolePeople = 0;

        Set<String> countedMultiPeople = new HashSet<>();
        for (OrgAssignmentRow a : rawAssignments) {
            boolean active = "ACTIVE".equals(a.status());
            Integer daysToEnd = (active && a.termEnd() != null)
                    ? (int) ChronoUnit.DAYS.between(today, a.termEnd())
                    : null;
            boolean exp14 = daysToEnd != null && daysToEnd <= 14;
            boolean exp60 = daysToEnd != null && daysToEnd > 14 && daysToEnd <= 60;
            boolean gradSoon = active && a.graduationDate() != null && !a.graduationDate().isAfter(today.plusDays(90));
            int roleCount = activeRolesPerPerson.getOrDefault(a.personId(), 0);
            boolean multiRole = active && roleCount > 1;
            if (exp14) expiring14Count++;
            if (exp60) expiring60Count++;
            if (gradSoon) graduatingCount++;
            if (multiRole && countedMultiPeople.add(a.personId())) multiRolePeople++;

            assignments.add(new OrgAssignmentView(
                    a.id(), a.positionId(), a.orgUnitId(), a.unitName(), a.positionTitle(), a.isLeader(),
                    a.personId(), a.personName(), a.graduationDate(), a.termStart(), a.termEnd(), a.status(),
                    a.handoverNotes(), a.handedOverAt(), exp14, exp60, gradSoon, multiRole, roleCount));
        }

        List<OrgPositionView> positions = rawPositions.stream()
                .map(p -> new OrgPositionView(
                        p.id(), p.orgUnitId(), p.title(), p.isLeader(), p.nominatingRequired(),
                        p.termMonths(), !filledPositions.contains(p.id())))
                .toList();

        Map<String, Long> vacantByUnit = new HashMap<>();
        for (OrgPositionView p : positions) {
            if (p.vacant()) {
                vacantByUnit.merge(p.orgUnitId(), 1L, Long::sum);
            }
        }

        List<OrgUnitView> units = rawUnits.stream()
                .map(u -> new OrgUnitView(
                        u.id(), u.name(), u.unitType(), u.parentId(), u.description(), u.colorToken(),
                        u.memberCount(), vacantByUnit.getOrDefault(u.id(), 0L), u.createdAt()))
                .toList();

        Set<String> writable = writableUnitIds(principal, rawUnits);
        boolean scoped = isScopedUser(principal.churchId(), principal.id());
        long vacantTotal = positions.stream().filter(OrgPositionView::vacant).count();

        return new OrgTreeResponse(
                units,
                positions,
                assignments,
                new ArrayList<>(writable),
                scoped,
                new OrgAlertsSummary(vacantTotal, expiring14Count, expiring60Count, graduatingCount, multiRolePeople)
        );
    }

    @Transactional
    public OrgUnitView createUnit(AppPrincipal principal, UnitRequest request, String remoteIp) {
        if (request.parentId() != null && !request.parentId().isBlank()) {
            ensureUnitExists(principal.churchId(), request.parentId());
            assertCanWriteUnit(principal, request.parentId());
        } else if (isScopedUser(principal.churchId(), principal.id())) {
            throw new ResponseStatusException(FORBIDDEN,
                    "Ministry leaders can only create sub-units inside their assigned ministry subtree.");
        }

        String id = UUID.randomUUID().toString();
        String color = normalizeColor(request.colorToken());
        String parentId = nullable(request.parentId());
        try {
            jdbcTemplate.update("""
                    INSERT INTO org_units (id, church_id, name, unit_type, parent_id, description, color_token, created_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), request.name().trim(), request.unitType().name(),
                    parentId, nullable(request.description()), color, principal.id());
            String mParent = (parentId != null && count("SELECT COUNT(*) FROM ministries WHERE church_id = ? AND id = ?", principal.churchId(), parentId) > 0)
                    ? parentId : null;
            String mType = request.unitType() == UnitType.DEPARTMENT && mParent != null ? "DEPARTMENT" : "MINISTRY";
            jdbcTemplate.update("""
                    INSERT IGNORE INTO ministries (id, church_id, name, description, ministry_type, parent_ministry_id, created_by_user_id)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, id, principal.churchId(), request.name().trim(), nullable(request.description()),
                    mType, mParent, principal.id());
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "An organizational unit with this name already exists");
        }
        writeAudit(principal, "ORG_UNIT_CREATED", "ORG_UNIT", id, remoteIp);
        return tree(principal).units().stream().filter(u -> u.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public OrgUnitView updateUnit(AppPrincipal principal, String id, UnitRequest request, String remoteIp) {
        ensureUnitExists(principal.churchId(), id);
        assertCanWriteUnit(principal, id);

        String parentId = nullable(request.parentId());
        if (parentId != null) {
            if (parentId.equals(id)) {
                throw new ResponseStatusException(BAD_REQUEST, "A unit cannot be its own parent");
            }
            ensureUnitExists(principal.churchId(), parentId);
            assertCanWriteUnit(principal, parentId);
            if (isDescendant(principal.churchId(), id, parentId)) {
                throw new ResponseStatusException(BAD_REQUEST, "Moving this unit under its own child would create a cycle");
            }
        }

        try {
            jdbcTemplate.update("""
                    UPDATE org_units SET name = ?, unit_type = ?, parent_id = ?, description = ?, color_token = ?
                    WHERE id = ? AND church_id = ? AND active = TRUE
                    """, request.name().trim(), request.unitType().name(), parentId,
                    nullable(request.description()), normalizeColor(request.colorToken()), id, principal.churchId());
            jdbcTemplate.update("""
                    UPDATE ministries SET name = ?, description = ? WHERE id = ? AND church_id = ?
                    """, request.name().trim(), nullable(request.description()), id, principal.churchId());
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "An organizational unit with this name already exists");
        }
        writeAudit(principal, "ORG_UNIT_UPDATED", "ORG_UNIT", id, remoteIp);
        return tree(principal).units().stream().filter(u -> u.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public void archiveUnit(AppPrincipal principal, String id, String remoteIp) {
        ensureUnitExists(principal.churchId(), id);
        assertCanWriteUnit(principal, id);
        if (count("SELECT COUNT(*) FROM org_units WHERE church_id = ? AND parent_id = ? AND active = TRUE", principal.churchId(), id) > 0) {
            throw new ResponseStatusException(CONFLICT, "Archive or move child units before archiving this unit");
        }
        jdbcTemplate.update("UPDATE org_units SET active = FALSE WHERE id = ? AND church_id = ?", id, principal.churchId());
        jdbcTemplate.update("UPDATE ministries SET active = FALSE WHERE id = ? AND church_id = ?", id, principal.churchId());
        writeAudit(principal, "ORG_UNIT_ARCHIVED", "ORG_UNIT", id, remoteIp);
    }

    @Transactional
    public OrgPositionView createPosition(AppPrincipal principal, PositionRequest request, String remoteIp) {
        ensureUnitExists(principal.churchId(), request.orgUnitId());
        assertCanWriteUnit(principal, request.orgUnitId());
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO org_positions (id, church_id, org_unit_id, title, is_leader, nominating_required, term_months)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), request.orgUnitId(), request.title().trim(),
                request.isLeader(), request.nominatingRequired(), request.termMonths());
        writeAudit(principal, "ORG_POSITION_CREATED", "ORG_POSITION", id, remoteIp);
        return tree(principal).positions().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    @Transactional
    public AssignmentCreationResult createAssignment(AppPrincipal principal, AssignmentRequest request, String remoteIp) {
        List<String> unitIds = jdbcTemplate.query("""
                SELECT org_unit_id FROM org_positions WHERE id = ? AND church_id = ? AND active = TRUE
                """, (rs, i) -> rs.getString("org_unit_id"), request.positionId(), principal.churchId());
        if (unitIds.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Position not found");
        assertCanWriteUnit(principal, unitIds.getFirst());
        ensurePersonExists(principal.churchId(), request.personId());

        if (request.termEnd() != null && request.termEnd().isBefore(request.termStart())) {
            throw new ResponseStatusException(BAD_REQUEST, "Term end date cannot be before term start date");
        }

        String status = request.nominated() ? "NOMINATED" : "ACTIVE";
        int existingActive = count("""
                SELECT COUNT(*) FROM org_assignments
                WHERE church_id = ? AND person_id = ? AND status = 'ACTIVE'
                """, principal.churchId(), request.personId());

        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO org_assignments
                    (id, church_id, position_id, person_id, term_start, term_end, status, created_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), request.positionId(), request.personId(),
                Date.valueOf(request.termStart()),
                request.termEnd() == null ? null : Date.valueOf(request.termEnd()),
                status, principal.id());
        writeAudit(principal, request.nominated() ? "ORG_NOMINATION_CREATED" : "ORG_ASSIGNMENT_CREATED",
                "ORG_ASSIGNMENT", id, remoteIp);

        OrgAssignmentView view = tree(principal).assignments().stream()
                .filter(a -> a.id().equals(id)).findFirst().orElseThrow();
        String multiRoleWarning = existingActive > 0
                ? "Warning: This member already holds " + existingActive + " active leadership role(s)."
                : null;
        return new AssignmentCreationResult(view, multiRoleWarning);
    }

    @Transactional
    public OrgAssignmentView approveNomination(AppPrincipal principal, String assignmentId, String remoteIp) {
        String unitId = assignmentUnitId(principal.churchId(), assignmentId);
        assertCanWriteUnit(principal, unitId);
        int updated = jdbcTemplate.update("""
                UPDATE org_assignments SET status = 'ACTIVE'
                WHERE id = ? AND church_id = ? AND status = 'NOMINATED'
                """, assignmentId, principal.churchId());
        if (updated == 0) {
            throw new ResponseStatusException(CONFLICT, "Only nominated assignments can be confirmed");
        }
        writeAudit(principal, "ORG_NOMINATION_APPROVED", "ORG_ASSIGNMENT", assignmentId, remoteIp);
        return tree(principal).assignments().stream().filter(a -> a.id().equals(assignmentId)).findFirst().orElseThrow();
    }

    @Transactional
    public HandoverResult handoverAssignment(AppPrincipal principal, String assignmentId, HandoverRequest request, String remoteIp) {
        List<OrgAssignmentRow> rows = jdbcTemplate.query("""
                SELECT a.id, a.position_id, p.org_unit_id, u.name AS unit_name, p.title AS position_title, p.is_leader,
                       a.person_id, pe.first_name, pe.middle_name, pe.last_name, pe.graduation_date,
                       a.term_start, a.term_end, a.status, a.handover_notes, a.handed_over_at, a.created_at
                FROM org_assignments a
                JOIN org_positions p ON p.church_id = a.church_id AND p.id = a.position_id
                JOIN org_units u ON u.church_id = p.church_id AND u.id = p.org_unit_id
                JOIN people pe ON pe.church_id = a.church_id AND pe.id = a.person_id
                WHERE a.id = ? AND a.church_id = ?
                """, (rs, i) -> new OrgAssignmentRow(
                rs.getString("id"), rs.getString("position_id"), rs.getString("org_unit_id"),
                rs.getString("unit_name"), rs.getString("position_title"), rs.getBoolean("is_leader"),
                rs.getString("person_id"),
                joinName(rs.getString("first_name"), rs.getString("middle_name"), rs.getString("last_name")),
                rs.getDate("graduation_date") == null ? null : rs.getDate("graduation_date").toLocalDate(),
                rs.getDate("term_start").toLocalDate(),
                rs.getDate("term_end") == null ? null : rs.getDate("term_end").toLocalDate(),
                rs.getString("status"), rs.getString("handover_notes"),
                rs.getTimestamp("handed_over_at") == null ? null : rs.getTimestamp("handed_over_at").toInstant(),
                rs.getTimestamp("created_at").toInstant()
        ), assignmentId, principal.churchId());
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Assignment not found");
        OrgAssignmentRow current = rows.getFirst();
        assertCanWriteUnit(principal, current.orgUnitId());
        if (!"ACTIVE".equals(current.status())) {
            throw new ResponseStatusException(CONFLICT, "Only active assignments can be handed over");
        }

        jdbcTemplate.update("""
                UPDATE org_assignments
                SET status = 'HANDED_OVER', handover_notes = ?, handed_over_at = CURRENT_TIMESTAMP,
                    term_end = COALESCE(term_end, ?)
                WHERE id = ? AND church_id = ?
                """, nullable(request.handoverNotes()), Date.valueOf(LocalDate.now()), assignmentId, principal.churchId());
        writeAudit(principal, "ORG_HANDOVER_COMPLETED", "ORG_ASSIGNMENT", assignmentId, remoteIp);

        OrgAssignmentView successorView = null;
        String multiRoleWarning = null;
        if (request.successorPersonId() != null && !request.successorPersonId().isBlank()) {
            LocalDate start = request.successorTermStart() != null ? request.successorTermStart() : LocalDate.now();
            AssignmentCreationResult created = createAssignment(
                    principal,
                    new AssignmentRequest(
                            current.positionId(),
                            request.successorPersonId(),
                            start,
                            request.successorTermEnd(),
                            false
                    ),
                    remoteIp);
            successorView = created.assignment();
            multiRoleWarning = created.multiRoleWarning();
        }
        return new HandoverResult(assignmentId, successorView, multiRoleWarning);
    }

    @Transactional
    public StarterTemplateResult applySdaStarterTemplate(AppPrincipal principal, String remoteIp) {
        if (isScopedUser(principal.churchId(), principal.id())) {
            throw new ResponseStatusException(FORBIDDEN, "Only church-wide administrators or clerks can apply the starter template");
        }

        record UnitSpec(String name, UnitType type, String parentName, String color, List<String> positions) { }
        List<UnitSpec> specs = List.of(
                new UnitSpec("Church Board", UnitType.BOARD, null, "violet", List.of("Chair (Pastor / First Elder)", "Church Clerk", "Church Treasurer")),
                new UnitSpec("Elders Council", UnitType.DEPARTMENT, "Church Board", "violet", List.of("First Elder", "Associate Elder")),
                new UnitSpec("Treasury & Stewardship", UnitType.DEPARTMENT, "Church Board", "teal", List.of("Church Treasurer", "Assistant Treasurer", "Stewardship Leader")),
                new UnitSpec("Clerkship", UnitType.DEPARTMENT, "Church Board", "teal", List.of("Church Clerk", "Assistant Clerk")),
                new UnitSpec("Sabbath School", UnitType.DEPARTMENT, "Church Board", "coral", List.of("Superintendent", "Secretary")),
                new UnitSpec("Personal Ministries", UnitType.DEPARTMENT, "Church Board", "coral", List.of("Leader", "Secretary")),
                new UnitSpec("Adventist Youth (AY)", UnitType.MINISTRY, "Church Board", "coral", List.of("AY Leader", "Secretary", "Treasurer")),
                new UnitSpec("Pathfinder & Adventurer", UnitType.MINISTRY, "Adventist Youth (AY)", "amber", List.of("Club Director", "Deputy Director")),
                new UnitSpec("Music & Choir", UnitType.MINISTRY, "Church Board", "violet", List.of("Choir Director", "Chorister")),
                new UnitSpec("Deacons & Deaconesses", UnitType.TEAM, "Church Board", "teal", List.of("Head Deacon", "Head Deaconess")),
                new UnitSpec("Women's Ministries", UnitType.MINISTRY, "Church Board", "coral", List.of("Leader")),
                new UnitSpec("Men's Ministries (AMO)", UnitType.MINISTRY, "Church Board", "teal", List.of("Leader")),
                new UnitSpec("Children's Ministries", UnitType.MINISTRY, "Church Board", "amber", List.of("Leader")),
                new UnitSpec("Communication & Media", UnitType.TEAM, "Church Board", "violet", List.of("Director", "AV Lead")),
                new UnitSpec("Health & Temperance", UnitType.MINISTRY, "Church Board", "teal", List.of("Leader")),
                new UnitSpec("Hospitality & Welfare", UnitType.TEAM, "Church Board", "coral", List.of("Coordinator"))
        );

        Map<String, String> nameToId = new LinkedHashMap<>();
        jdbcTemplate.query("SELECT id, name FROM org_units WHERE church_id = ?", rs -> {
            nameToId.put(rs.getString("name"), rs.getString("id"));
        }, principal.churchId());

        int unitsCreated = 0;
        int positionsCreated = 0;
        for (UnitSpec spec : specs) {
            String unitId = nameToId.get(spec.name());
            if (unitId == null) {
                unitId = UUID.randomUUID().toString();
                String parentId = spec.parentName() == null ? null : nameToId.get(spec.parentName());
                jdbcTemplate.update("""
                        INSERT INTO org_units (id, church_id, name, unit_type, parent_id, color_token, created_by_user_id)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """, unitId, principal.churchId(), spec.name(), spec.type().name(),
                        parentId, spec.color(), principal.id());
                jdbcTemplate.update("""
                        INSERT IGNORE INTO ministries (id, church_id, name, ministry_type, created_by_user_id)
                        VALUES (?, ?, ?, ?, ?)
                        """, unitId, principal.churchId(), spec.name(),
                        spec.type() == UnitType.DEPARTMENT ? "DEPARTMENT" : "MINISTRY", principal.id());
                nameToId.put(spec.name(), unitId);
                unitsCreated++;
            }
            for (int i = 0; i < spec.positions().size(); i++) {
                String posTitle = spec.positions().get(i);
                int exists = count("""
                        SELECT COUNT(*) FROM org_positions WHERE church_id = ? AND org_unit_id = ? AND title = ?
                        """, principal.churchId(), unitId, posTitle);
                if (exists == 0) {
                    jdbcTemplate.update("""
                            INSERT INTO org_positions (id, church_id, org_unit_id, title, is_leader, nominating_required, term_months)
                            VALUES (?, ?, ?, ?, ?, TRUE, 12)
                            """, UUID.randomUUID().toString(), principal.churchId(), unitId, posTitle, i == 0);
                    positionsCreated++;
                }
            }
        }
        writeAudit(principal, "ORG_STARTER_TEMPLATE_APPLIED", "ORG_UNIT", principal.churchId(), remoteIp);
        return new StarterTemplateResult(unitsCreated, positionsCreated);
    }

    public List<MemberRoleSummary> personRoles(AppPrincipal principal, String personId) {
        return jdbcTemplate.query("""
                SELECT a.id, u.id AS unit_id, u.name AS unit_name, u.unit_type, p.title AS position_title,
                       a.term_start, a.term_end, a.status
                FROM org_assignments a
                JOIN org_positions p ON p.church_id = a.church_id AND p.id = a.position_id
                JOIN org_units u ON u.church_id = p.church_id AND u.id = p.org_unit_id
                WHERE a.church_id = ? AND a.person_id = ? AND u.active = TRUE
                ORDER BY FIELD(a.status, 'ACTIVE', 'NOMINATED', 'HANDED_OVER', 'ENDED'), a.term_start DESC
                """, (rs, i) -> new MemberRoleSummary(
                rs.getString("id"),
                rs.getString("unit_id"),
                rs.getString("unit_name"),
                rs.getString("unit_type"),
                rs.getString("position_title"),
                rs.getDate("term_start").toLocalDate(),
                rs.getDate("term_end") == null ? null : rs.getDate("term_end").toLocalDate(),
                rs.getString("status")
        ), principal.churchId(), personId);
    }

    public void assertCanWriteUnit(AppPrincipal principal, String targetUnitId) {
        if (!isScopedUser(principal.churchId(), principal.id())) {
            return;
        }
        List<OrgUnitRow> rawUnits = jdbcTemplate.query("""
                SELECT id, name, unit_type, parent_id, description, color_token, active, 0 AS member_count, created_at
                FROM org_units WHERE church_id = ? AND active = TRUE
                """, (rs, i) -> new OrgUnitRow(
                rs.getString("id"), rs.getString("name"), UnitType.valueOf(rs.getString("unit_type")),
                rs.getString("parent_id"), rs.getString("description"), rs.getString("color_token"),
                rs.getBoolean("active"), 0L, rs.getTimestamp("created_at").toInstant()
        ), principal.churchId());
        Set<String> allowed = writableUnitIds(principal, rawUnits);
        if (!allowed.contains(targetUnitId)) {
            throw new ResponseStatusException(FORBIDDEN,
                    "Ministry leaders can only edit units within their assigned ministry subtree.");
        }
    }

    private Set<String> writableUnitIds(AppPrincipal principal, List<OrgUnitRow> units) {
        if (!isScopedUser(principal.churchId(), principal.id())) {
            Set<String> all = new HashSet<>();
            for (OrgUnitRow u : units) all.add(u.id());
            return all;
        }
        String personId = userPersonId(principal.churchId(), principal.id());
        if (personId == null) {
            return Set.of();
        }
        List<String> rootIds = jdbcTemplate.query("""
                SELECT DISTINCT p.org_unit_id
                FROM org_assignments a
                JOIN org_positions p ON p.church_id = a.church_id AND p.id = a.position_id
                WHERE a.church_id = ? AND a.person_id = ? AND a.status = 'ACTIVE' AND p.is_leader = TRUE
                """, (rs, i) -> rs.getString("org_unit_id"), principal.churchId(), personId);

        Map<String, List<String>> children = new HashMap<>();
        for (OrgUnitRow u : units) {
            if (u.parentId() != null) {
                children.computeIfAbsent(u.parentId(), ignored -> new ArrayList<>()).add(u.id());
            }
        }
        Set<String> allowed = new HashSet<>();
        Queue<String> queue = new ArrayDeque<>(rootIds);
        while (!queue.isEmpty()) {
            String next = queue.poll();
            if (allowed.add(next)) {
                for (String child : children.getOrDefault(next, List.of())) {
                    queue.add(child);
                }
            }
        }
        return allowed;
    }

    private boolean isScopedUser(String churchId, String userId) {
        List<Boolean> list = jdbcTemplate.query(
                "SELECT ministry_scope_only FROM app_users WHERE church_id = ? AND id = ?",
                (rs, i) -> rs.getBoolean("ministry_scope_only"), churchId, userId);
        return !list.isEmpty() && Boolean.TRUE.equals(list.getFirst());
    }

    private String userPersonId(String churchId, String userId) {
        List<String> list = jdbcTemplate.query(
                "SELECT person_id FROM app_users WHERE church_id = ? AND id = ?",
                (rs, i) -> rs.getString("person_id"), churchId, userId);
        return list.isEmpty() ? null : list.getFirst();
    }

    private boolean isDescendant(String churchId, String rootId, String candidateId) {
        List<OrgUnitRow> rows = jdbcTemplate.query(
                "SELECT id, parent_id FROM org_units WHERE church_id = ? AND active = TRUE",
                (rs, i) -> new OrgUnitRow(rs.getString("id"), "", UnitType.MINISTRY, rs.getString("parent_id"), "", "coral", true, 0L, Instant.now()),
                churchId);
        Map<String, List<String>> children = new HashMap<>();
        for (OrgUnitRow row : rows) {
            if (row.parentId() != null) {
                children.computeIfAbsent(row.parentId(), ignored -> new ArrayList<>()).add(row.id());
            }
        }
        Queue<String> queue = new ArrayDeque<>(children.getOrDefault(rootId, List.of()));
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            String next = queue.poll();
            if (next.equals(candidateId)) return true;
            if (visited.add(next)) {
                queue.addAll(children.getOrDefault(next, List.of()));
            }
        }
        return false;
    }

    private String assignmentUnitId(String churchId, String assignmentId) {
        List<String> units = jdbcTemplate.query("""
                SELECT p.org_unit_id FROM org_assignments a
                JOIN org_positions p ON p.church_id = a.church_id AND p.id = a.position_id
                WHERE a.id = ? AND a.church_id = ?
                """, (rs, i) -> rs.getString("org_unit_id"), assignmentId, churchId);
        if (units.isEmpty()) throw new ResponseStatusException(NOT_FOUND, "Assignment not found");
        return units.getFirst();
    }

    private void ensureUnitExists(String churchId, String unitId) {
        if (count("SELECT COUNT(*) FROM org_units WHERE church_id = ? AND id = ? AND active = TRUE", churchId, unitId) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Organizational unit not found");
        }
    }

    private void ensurePersonExists(String churchId, String personId) {
        if (count("SELECT COUNT(*) FROM people WHERE church_id = ? AND id = ? AND active = TRUE", churchId, personId) == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Active church member not found");
        }
    }

    private int count(String sql, Object... args) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }

    private void writeAudit(AppPrincipal principal, String action, String type, String entityId, String remoteIp) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, ?, ?, ?, ?)
                """, principal.churchId(), principal.id(), action, type, entityId, remoteIp);
    }

    private String normalizeColor(String color) {
        if (color != null && List.of("coral", "violet", "teal", "amber").contains(color.trim().toLowerCase())) {
            return color.trim().toLowerCase();
        }
        return "coral";
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String joinName(String f, String m, String l) {
        return String.join(" ", java.util.Arrays.stream(new String[]{f, m, l})
                .filter(s -> s != null && !s.isBlank()).toList());
    }

    public enum UnitType { CHURCH, BOARD, DEPARTMENT, MINISTRY, TEAM }

    public record UnitRequest(String name, UnitType unitType, String parentId, String description, String colorToken) { }
    public record PositionRequest(String orgUnitId, String title, boolean isLeader, boolean nominatingRequired, int termMonths) { }
    public record AssignmentRequest(String positionId, String personId, LocalDate termStart, LocalDate termEnd, boolean nominated) { }
    public record HandoverRequest(String handoverNotes, String successorPersonId, LocalDate successorTermStart, LocalDate successorTermEnd) { }

    public record OrgUnitView(String id, String name, UnitType unitType, String parentId, String description,
                              String colorToken, long memberCount, long vacantPositionCount, Instant createdAt) { }
    public record OrgPositionView(String id, String orgUnitId, String title, boolean isLeader,
                                  boolean nominatingRequired, int termMonths, boolean vacant) { }
    public record OrgAssignmentView(String id, String positionId, String orgUnitId, String unitName, String positionTitle,
                                    boolean isLeader, String personId, String personName, LocalDate graduationDate,
                                    LocalDate termStart, LocalDate termEnd, String status, String handoverNotes,
                                    Instant handedOverAt, boolean expiring14, boolean expiring60, boolean graduatingSoon,
                                    boolean multiRole, int activeRoleCount) { }
    public record OrgAlertsSummary(long vacantPositions, int expiring14Days, int expiring60Days,
                                   int graduatingSoon, int multiRolePeople) { }
    public record OrgTreeResponse(List<OrgUnitView> units, List<OrgPositionView> positions,
                                  List<OrgAssignmentView> assignments, List<String> writableUnitIds,
                                  boolean ministryScoped, OrgAlertsSummary alerts) { }
    public record AssignmentCreationResult(OrgAssignmentView assignment, String multiRoleWarning) { }
    public record HandoverResult(String endedAssignmentId, OrgAssignmentView successorAssignment, String multiRoleWarning) { }
    public record StarterTemplateResult(int unitsCreated, int positionsCreated) { }
    public record MemberRoleSummary(String assignmentId, String unitId, String unitName, String unitType,
                                    String positionTitle, LocalDate termStart, LocalDate termEnd, String status) { }

    private record OrgUnitRow(String id, String name, UnitType unitType, String parentId, String description,
                              String colorToken, boolean active, long memberCount, Instant createdAt) { }
    private record OrgPositionRow(String id, String orgUnitId, String title, boolean isLeader,
                                  boolean nominatingRequired, int termMonths, boolean active) { }
    private record OrgAssignmentRow(String id, String positionId, String orgUnitId, String unitName, String positionTitle,
                                    boolean isLeader, String personId, String personName, LocalDate graduationDate,
                                    LocalDate termStart, LocalDate termEnd, String status, String handoverNotes,
                                    Instant handedOverAt, Instant createdAt) { }
}
