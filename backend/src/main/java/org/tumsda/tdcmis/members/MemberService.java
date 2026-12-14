package org.tumsda.tdcmis.members;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;
import org.springframework.web.multipart.MultipartFile;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class MemberService {
    private static final Logger LOGGER = Logger.getLogger(MemberService.class.getName());
    private static final String MEMBER_SELECT = """
            SELECT p.id, m.id AS membership_id, p.first_name, p.middle_name, p.last_name, p.preferred_name,
                   p.phone, p.email, p.address, m.membership_number, m.status, m.membership_date,
                   p.baptism_status, p.baptism_date, p.profile_photo_public_id, p.profile_photo_version, p.profile_photo_format,
                   p.version, p.graduation_date, p.birth_date
            FROM people p
            LEFT JOIN (
                SELECT id, church_id, person_id, membership_number, status, membership_date,
                       ROW_NUMBER() OVER (PARTITION BY church_id, person_id ORDER BY updated_at DESC, id DESC) AS rn
                FROM memberships
            ) m ON m.church_id = p.church_id AND m.person_id = p.id AND m.rn = 1
            """;

    private final JdbcTemplate jdbcTemplate;
    private final CloudinaryPhotoService photoService;

    public MemberService(JdbcTemplate jdbcTemplate, CloudinaryPhotoService photoService) {
        this.jdbcTemplate = jdbcTemplate;
        this.photoService = photoService;
    }

    public List<MemberResponse> search(AppPrincipal principal, String search, int limit) {
        String normalizedSearch = search == null || search.isBlank() ? null : escapeLike(search.trim());
        String sql = MEMBER_SELECT + " WHERE p.church_id = ? AND p.active = TRUE";
        if (normalizedSearch != null) {
            sql += " AND (p.first_name LIKE ? ESCAPE '!' OR p.middle_name LIKE ? ESCAPE '!'"
                    + " OR p.last_name LIKE ? ESCAPE '!' OR p.preferred_name LIKE ? ESCAPE '!'"
                    + " OR p.phone LIKE ? ESCAPE '!' OR p.email LIKE ? ESCAPE '!')";
        }
        sql += " ORDER BY p.last_name, p.first_name LIMIT ?";

        if (normalizedSearch == null) {
            return jdbcTemplate.query(sql, (result, row) -> mapMember(result), principal.churchId(), limit);
        }
        String pattern = "%" + normalizedSearch + "%";
        return jdbcTemplate.query(sql, (result, row) -> mapMember(result), principal.churchId(),
                pattern, pattern, pattern, pattern, pattern, pattern, limit);
    }

    public MemberPage searchPage(AppPrincipal principal, String search, int offset, int limit) {
        String normalizedSearch = search == null || search.isBlank() ? null : escapeLike(search.trim());
        StringBuilder where = new StringBuilder(" WHERE p.church_id = ? AND p.active = TRUE");
        List<Object> countParams = new ArrayList<>();
        countParams.add(principal.churchId());
        if (normalizedSearch != null) {
            where.append(" AND (p.first_name LIKE ? ESCAPE '!' OR p.middle_name LIKE ? ESCAPE '!'"
                    + " OR p.last_name LIKE ? ESCAPE '!' OR p.preferred_name LIKE ? ESCAPE '!'"
                    + " OR p.phone LIKE ? ESCAPE '!' OR p.email LIKE ? ESCAPE '!')");
            String pattern = "%" + normalizedSearch + "%";
            for (int i = 0; i < 6; i++) countParams.add(pattern);
        }
        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM people p" + where,
                Long.class,
                countParams.toArray());
        long totalCount = total == null ? 0L : total;

        List<Object> pageParams = new ArrayList<>(countParams);
        pageParams.add(limit);
        pageParams.add(offset);
        List<MemberResponse> members = jdbcTemplate.query(
                MEMBER_SELECT + where + " ORDER BY p.last_name, p.first_name LIMIT ? OFFSET ?",
                (result, row) -> mapMember(result),
                pageParams.toArray());
        boolean hasMore = offset + members.size() < totalCount;
        return new MemberPage(members, totalCount, offset, limit, hasMore);
    }

    public record MemberPage(List<MemberResponse> members, long totalCount, int offset, int limit, boolean hasMore) { }

    public MemberResponse get(AppPrincipal principal, String id) {
        List<MemberResponse> members = jdbcTemplate.query(
                MEMBER_SELECT + " WHERE p.church_id = ? AND p.id = ? AND p.active = TRUE",
                (result, row) -> mapMember(result), principal.churchId(), id);
        if (members.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Member not found");
        }
        return members.getFirst();
    }

    @Transactional
    public MemberResponse create(AppPrincipal principal, MemberWriteRequest request, String remoteIp) {
        BaptismStatus baptismStatus = normalizeBaptism(request.baptismStatus(), request.baptismDate());
        String personId = UUID.randomUUID().toString();
        String membershipId = UUID.randomUUID().toString();
        try {
            jdbcTemplate.update("""
                    INSERT INTO people (id, church_id, first_name, middle_name, last_name, preferred_name, phone, email, address,
                        baptism_status, baptism_date, graduation_date, birth_date)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, personId, principal.churchId(), request.firstName().trim(), nullable(request.middleName()),
                    request.lastName().trim(), nullable(request.preferredName()), nullable(request.phone()),
                    nullable(request.email()), nullable(request.address()), baptismStatus.name(),
                    sqlDate(request.baptismDate()), sqlDate(request.graduationDate()), sqlDate(request.birthDate()));
            jdbcTemplate.update("""
                    INSERT INTO memberships (id, church_id, person_id, membership_number, status, membership_date)
                    VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                    """, membershipId, principal.churchId(), personId, nullable(request.membershipNumber()), sqlDate(request.membershipDate()));
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "That membership number is already in use");
        }
        writeAudit(principal, "MEMBER_CREATED", personId, remoteIp);
        return get(principal, personId);
    }

    @Transactional
    public MemberResponse update(AppPrincipal principal, String id, MemberWriteRequest request, String remoteIp) {
        BaptismStatus baptismStatus = normalizeBaptism(request.baptismStatus(), request.baptismDate());
        Integer existing = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM people WHERE id = ? AND church_id = ? AND active = TRUE",
                Integer.class, id, principal.churchId());
        if (existing == null || existing == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Member not found");
        }
        int changed;
        if (request.expectedVersion() != null) {
            changed = jdbcTemplate.update("""
                    UPDATE people SET first_name = ?, middle_name = ?, last_name = ?, preferred_name = ?,
                        phone = ?, email = ?, address = ?, baptism_status = ?, baptism_date = ?, graduation_date = ?, birth_date = ?, version = version + 1
                    WHERE id = ? AND church_id = ? AND active = TRUE AND version = ?
                    """, request.firstName().trim(), nullable(request.middleName()), request.lastName().trim(),
                    nullable(request.preferredName()), nullable(request.phone()), nullable(request.email()),
                    nullable(request.address()), baptismStatus.name(), sqlDate(request.baptismDate()),
                    sqlDate(request.graduationDate()), sqlDate(request.birthDate()), id, principal.churchId(), request.expectedVersion());
            if (changed == 0) {
                throw new ResponseStatusException(CONFLICT, "This record was changed by another user. Reload before saving?");
            }
        } else {
            jdbcTemplate.update("""
                    UPDATE people SET first_name = ?, middle_name = ?, last_name = ?, preferred_name = ?,
                        phone = ?, email = ?, address = ?, baptism_status = ?, baptism_date = ?, graduation_date = ?, birth_date = ?, version = version + 1
                    WHERE id = ? AND church_id = ? AND active = TRUE
                    """, request.firstName().trim(), nullable(request.middleName()), request.lastName().trim(),
                    nullable(request.preferredName()), nullable(request.phone()), nullable(request.email()),
                    nullable(request.address()), baptismStatus.name(), sqlDate(request.baptismDate()),
                    sqlDate(request.graduationDate()), sqlDate(request.birthDate()), id, principal.churchId());
        }

        List<String> memberships = jdbcTemplate.query("""
                SELECT id FROM memberships WHERE church_id = ? AND person_id = ?
                ORDER BY updated_at DESC, id DESC LIMIT 1
                """, (result, row) -> result.getString("id"), principal.churchId(), id);
        try {
            if (memberships.isEmpty()) {
                jdbcTemplate.update("""
                        INSERT INTO memberships (id, church_id, person_id, membership_number, status, membership_date)
                        VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                        """, UUID.randomUUID().toString(), principal.churchId(), id,
                        nullable(request.membershipNumber()), sqlDate(request.membershipDate()));
            } else {
                jdbcTemplate.update("""
                        UPDATE memberships SET membership_number = ?, membership_date = ?
                        WHERE id = ? AND church_id = ? AND person_id = ?
                        """, nullable(request.membershipNumber()), sqlDate(request.membershipDate()),
                        memberships.getFirst(), principal.churchId(), id);
            }
        } catch (DuplicateKeyException exception) {
            throw new ResponseStatusException(CONFLICT, "That membership number is already in use");
        }
        writeAudit(principal, "MEMBER_UPDATED", id, remoteIp);
        return get(principal, id);
    }

    public MemberResponse uploadPhoto(AppPrincipal principal, String id, MultipartFile file, String remoteIp) {
        get(principal, id);
        String oldPhotoId = currentPhotoId(principal.churchId(), id);
        CloudinaryPhotoService.CloudinaryPhoto photo = photoService.upload(principal.churchId(), id, file);
        jdbcTemplate.update("""
                UPDATE people SET profile_photo_public_id = ?, profile_photo_version = ?, profile_photo_format = ?
                WHERE id = ? AND church_id = ? AND active = TRUE
                """, photo.publicId(), photo.version(), photo.format(), id, principal.churchId());
        writeAudit(principal, "MEMBER_PHOTO_UPLOADED", id, remoteIp);
        if (oldPhotoId != null && !oldPhotoId.equals(photo.publicId())) cleanupPhoto(oldPhotoId);
        return get(principal, id);
    }

    public MemberResponse removePhoto(AppPrincipal principal, String id, String remoteIp) {
        get(principal, id);
        String oldPhotoId = currentPhotoId(principal.churchId(), id);
        jdbcTemplate.update("""
                UPDATE people SET profile_photo_public_id = NULL, profile_photo_version = NULL, profile_photo_format = NULL
                WHERE id = ? AND church_id = ? AND active = TRUE
                """, id, principal.churchId());
        if (oldPhotoId != null) {
            writeAudit(principal, "MEMBER_PHOTO_REMOVED", id, remoteIp);
            cleanupPhoto(oldPhotoId);
        }
        return get(principal, id);
    }

    private String currentPhotoId(String churchId, String memberId) {
        List<String> ids = jdbcTemplate.query("SELECT profile_photo_public_id FROM people WHERE id = ? AND church_id = ? AND active = TRUE",
                (result, row) -> result.getString("profile_photo_public_id"), memberId, churchId);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private void cleanupPhoto(String publicId) {
        try {
            photoService.delete(publicId);
        } catch (RuntimeException exception) {
            LOGGER.warning("Cloudinary could not remove a replaced/removed member profile image; a private orphan asset may remain.");
        }
    }

    @Transactional
    public void archive(AppPrincipal principal, String id, String remoteIp) {
        int changed = jdbcTemplate.update(
                "UPDATE people SET active = FALSE WHERE id = ? AND church_id = ? AND active = TRUE",
                id, principal.churchId());
        if (changed == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Member not found");
        }
        writeAudit(principal, "MEMBER_ARCHIVED", id, remoteIp);
    }

    @Transactional
    public RevealedMemberContact revealContact(AppPrincipal principal, String id, String remoteIp) {
        MemberResponse member = get(principal, id);
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip, sensitive_access)
                VALUES (?, ?, 'MEMBER_PII_REVEALED', 'MEMBER', ?, ?, TRUE)
                """, principal.churchId(), principal.id(), id, remoteIp);
        return new RevealedMemberContact(member.id(), member.phone(), member.membershipNumber(), member.email(), member.address());
    }

    private MemberResponse mapMember(java.sql.ResultSet result) throws java.sql.SQLException {
        Date membershipDate = result.getDate("membership_date");
        Date baptismDate = result.getDate("baptism_date");
        long photoVersion = result.getLong("profile_photo_version");
        Long nullablePhotoVersion = result.wasNull() ? null : photoVersion;
        String photoPublicId = result.getString("profile_photo_public_id");
        String photoFormat = result.getString("profile_photo_format");
        Date gradDate = result.getDate("graduation_date");
        Date birthDate = result.getDate("birth_date");
        return new MemberResponse(
                result.getString("id"), result.getString("membership_id"),
                result.getString("first_name"), result.getString("middle_name"),
                result.getString("last_name"), result.getString("preferred_name"),
                result.getString("phone"), result.getString("email"), result.getString("address"),
                result.getString("membership_number"), result.getString("status"),
                membershipDate == null ? null : membershipDate.toLocalDate(),
                BaptismStatus.valueOf(result.getString("baptism_status")),
                baptismDate == null ? null : baptismDate.toLocalDate(),
                photoPublicId == null || nullablePhotoVersion == null || photoFormat == null ? null
                        : photoService.deliveryUrl(photoPublicId, nullablePhotoVersion, photoFormat),
                result.getLong("version"),
                gradDate == null ? null : gradDate.toLocalDate(),
                birthDate == null ? null : birthDate.toLocalDate());
    }

    static BaptismStatus normalizeBaptism(BaptismStatus baptismStatus, LocalDate baptismDate) {
        BaptismStatus normalized = baptismStatus == null ? BaptismStatus.UNCONFIRMED : baptismStatus;
        if (normalized != BaptismStatus.BAPTIZED && baptismDate != null) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,
                    "A baptism date can only be provided when baptism status is Baptized");
        }
        if (baptismDate != null && baptismDate.isAfter(LocalDate.now())) {
            throw new ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "Baptism date cannot be in the future");
        }
        return normalized;
    }

    private String nullable(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private Date sqlDate(LocalDate date) {
        return date == null ? null : Date.valueOf(date);
    }

    private String escapeLike(String value) {
        return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private void writeAudit(AppPrincipal principal, String action, String memberId, String remoteIp) {
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, ?, 'MEMBER', ?, ?)
                """, principal.churchId(), principal.id(), action, memberId, remoteIp);
    }

    public record MemberWriteRequest(
            String firstName,
            String middleName,
            String lastName,
            String preferredName,
            String phone,
            String email,
            String address,
            String membershipNumber,
            LocalDate membershipDate,
            BaptismStatus baptismStatus,
            LocalDate baptismDate,
            Long expectedVersion,
            LocalDate graduationDate,
            LocalDate birthDate) {
        public MemberWriteRequest(
                String firstName, String middleName, String lastName, String preferredName,
                String phone, String email, String address, String membershipNumber,
                LocalDate membershipDate, BaptismStatus baptismStatus, LocalDate baptismDate) {
            this(firstName, middleName, lastName, preferredName, phone, email, address,
                    membershipNumber, membershipDate, baptismStatus, baptismDate, null, null, null);
        }

        public MemberWriteRequest(
                String firstName, String middleName, String lastName, String preferredName,
                String phone, String email, String address, String membershipNumber,
                LocalDate membershipDate, BaptismStatus baptismStatus, LocalDate baptismDate, Long expectedVersion) {
            this(firstName, middleName, lastName, preferredName, phone, email, address,
                    membershipNumber, membershipDate, baptismStatus, baptismDate, expectedVersion, null, null);
        }

        public MemberWriteRequest(
                String firstName, String middleName, String lastName, String preferredName,
                String phone, String email, String address, String membershipNumber,
                LocalDate membershipDate, BaptismStatus baptismStatus, LocalDate baptismDate,
                Long expectedVersion, LocalDate graduationDate) {
            this(firstName, middleName, lastName, preferredName, phone, email, address,
                    membershipNumber, membershipDate, baptismStatus, baptismDate, expectedVersion, graduationDate, null);
        }
    }

    public enum BaptismStatus { BAPTIZED, NOT_BAPTIZED, UNCONFIRMED }

    public record MemberResponse(
            String id,
            String membershipId,
            String firstName,
            String middleName,
            String lastName,
            String preferredName,
            String phone,
            String email,
            String address,
            String membershipNumber,
            String status,
            LocalDate membershipDate,
            BaptismStatus baptismStatus,
            LocalDate baptismDate,
            String profilePhotoUrl,
            long version,
            LocalDate graduationDate,
            LocalDate birthDate) {
        public MemberResponse(
                String id, String membershipId, String firstName, String middleName,
                String lastName, String preferredName, String phone, String email,
                String address, String membershipNumber, String status, LocalDate membershipDate,
                BaptismStatus baptismStatus, LocalDate baptismDate, String profilePhotoUrl) {
            this(id, membershipId, firstName, middleName, lastName, preferredName, phone, email,
                    address, membershipNumber, status, membershipDate, baptismStatus, baptismDate,
                    profilePhotoUrl, 0L, null, null);
        }

        public MemberResponse(
                String id, String membershipId, String firstName, String middleName,
                String lastName, String preferredName, String phone, String email,
                String address, String membershipNumber, String status, LocalDate membershipDate,
                BaptismStatus baptismStatus, LocalDate baptismDate, String profilePhotoUrl,
                long version, LocalDate graduationDate) {
            this(id, membershipId, firstName, middleName, lastName, preferredName, phone, email,
                    address, membershipNumber, status, membershipDate, baptismStatus, baptismDate,
                    profilePhotoUrl, version, graduationDate, null);
        }
    }

    public record RevealedMemberContact(
            String id,
            String phone,
            String membershipNumber,
            String email,
            String address) {
    }
}