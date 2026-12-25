package com.infsys.portal.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StudentPortalMemberRepository extends JpaRepository<StudentPortalMember, StudentPortalMember.Key> {
    List<StudentPortalMember> findByIdPortalIdOrderByAddedAtAsc(long portalId);
    void deleteByIdPortalIdAndIdStudentProfileId(long portalId, long studentProfileId);
}
