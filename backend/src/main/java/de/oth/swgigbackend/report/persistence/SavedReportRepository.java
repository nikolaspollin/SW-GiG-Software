package de.oth.swgigbackend.report.persistence;

import de.oth.swgigbackend.report.domain.SavedReport;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface SavedReportRepository extends JpaRepository<SavedReport, UUID> {
    @EntityGraph(attributePaths = "owner")
    @Query("""
            select r from SavedReport r
            where :name = '' or locate(lower(:name), lower(r.name)) > 0
            """)
    Page<SavedReport> search(String name, Pageable pageable);
}
