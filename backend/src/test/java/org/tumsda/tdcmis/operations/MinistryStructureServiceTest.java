package org.tumsda.tdcmis.operations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MinistryStructureServiceTest {
    @Mock
    private JdbcTemplate jdbcTemplate;

    private final AppPrincipal leader = new AppPrincipal("user-leader", "church-1", "ay", "AY Leader", List.of());

    @Test
    @SuppressWarnings("unchecked")
    void scopedLeaderCanWriteInsideOwnSubtreeButIsBlockedOutside() throws Exception {
        MinistryStructureService service = new MinistryStructureService(jdbcTemplate);
        when(jdbcTemplate.query(startsWith("SELECT ministry_scope_only"), any(RowMapper.class), eq("church-1"), eq("user-leader")))
                .thenReturn(List.of(true));
        when(jdbcTemplate.query(startsWith("SELECT person_id"), any(RowMapper.class), eq("church-1"), eq("user-leader")))
                .thenReturn(List.of("person-1"));
        when(jdbcTemplate.query(startsWith("SELECT DISTINCT p.org_unit_id"), any(RowMapper.class), eq("church-1"), eq("person-1")))
                .thenReturn(List.of("unit-ay"));

        doAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(1);
            ResultSet r1 = mockUnitRow("unit-ay", null);
            ResultSet r2 = mockUnitRow("unit-pathfinder", "unit-ay");
            ResultSet r3 = mockUnitRow("unit-music", null);
            return List.of(mapper.mapRow(r1, 0), mapper.mapRow(r2, 1), mapper.mapRow(r3, 2));
        }).when(jdbcTemplate).query(startsWith("SELECT id, name, unit_type"), any(RowMapper.class), eq("church-1"));

        assertDoesNotThrow(() -> service.assertCanWriteUnit(leader, "unit-ay"));
        assertDoesNotThrow(() -> service.assertCanWriteUnit(leader, "unit-pathfinder"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.assertCanWriteUnit(leader, "unit-music"));
        assertEquals(403, ex.getStatusCode().value());
    }

    @Test
    @SuppressWarnings("unchecked")
    void cycleParentUpdateIsRejected() throws Exception {
        MinistryStructureService service = new MinistryStructureService(jdbcTemplate);
        when(jdbcTemplate.queryForObject(startsWith("SELECT COUNT(*) FROM org_units"), eq(Integer.class), any(Object[].class)))
                .thenReturn(1);
        when(jdbcTemplate.query(startsWith("SELECT ministry_scope_only"), any(RowMapper.class), eq("church-1"), eq("user-leader")))
                .thenReturn(List.of(false));
        doAnswer(inv -> {
            RowMapper<Object> mapper = inv.getArgument(1);
            ResultSet r1 = mockCycleRow("unit-ay", null);
            ResultSet r2 = mockCycleRow("unit-pathfinder", "unit-ay");
            return List.of(mapper.mapRow(r1, 0), mapper.mapRow(r2, 1));
        }).when(jdbcTemplate).query(startsWith("SELECT id, parent_id FROM org_units"), any(RowMapper.class), eq("church-1"));

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.updateUnit(
                        leader,
                        "unit-ay",
                        new MinistryStructureService.UnitRequest("AY", MinistryStructureService.UnitType.MINISTRY, "unit-pathfinder", null, "coral"),
                        "127.0.0.1"));
        assertEquals(400, ex.getStatusCode().value());
    }

    private ResultSet mockUnitRow(String id, String parentId) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("id")).thenReturn(id);
        when(rs.getString("name")).thenReturn(id);
        when(rs.getString("unit_type")).thenReturn("MINISTRY");
        when(rs.getString("parent_id")).thenReturn(parentId);
        when(rs.getString("description")).thenReturn(null);
        when(rs.getString("color_token")).thenReturn("coral");
        when(rs.getBoolean("active")).thenReturn(true);
        when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(Instant.now()));
        return rs;
    }

    private ResultSet mockCycleRow(String id, String parentId) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("id")).thenReturn(id);
        when(rs.getString("parent_id")).thenReturn(parentId);
        return rs;
    }
}
