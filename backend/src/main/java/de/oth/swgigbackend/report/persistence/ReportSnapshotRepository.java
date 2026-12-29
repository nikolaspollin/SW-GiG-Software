package de.oth.swgigbackend.report.persistence;

import de.oth.swgigbackend.report.domain.ReportSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ReportSnapshotRepository extends JpaRepository<ReportSnapshot, UUID> {
}
