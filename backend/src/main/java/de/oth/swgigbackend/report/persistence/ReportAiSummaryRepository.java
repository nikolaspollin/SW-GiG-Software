package de.oth.swgigbackend.report.persistence;

import de.oth.swgigbackend.report.domain.ReportAiSummary;
import de.oth.swgigbackend.report.domain.SummaryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ReportAiSummaryRepository extends JpaRepository<ReportAiSummary, UUID> {
    @EntityGraph(attributePaths = {"report", "snapshot"})
    @Query("""
            select s from ReportAiSummary s
            where (:reportId is null or s.report.id = :reportId)
              and (:status is null or s.status = :status)
              and (:query = '' or lower(s.text) like lower(concat('%', :query, '%')))
            """)
    Page<ReportAiSummary> search(@Param("reportId") UUID reportId,
                                 @Param("status") SummaryStatus status,
                                 @Param("query") String query,
                                 Pageable pageable);

    List<ReportAiSummary> findAllByReportId(UUID reportId);
}
