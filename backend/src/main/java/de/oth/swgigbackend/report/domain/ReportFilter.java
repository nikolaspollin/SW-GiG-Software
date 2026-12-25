package de.oth.swgigbackend.report.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/** One filter criterion of a saved report (US33). A report can have any number of them. */
@Embeddable
public record ReportFilter(
        @Enumerated(EnumType.STRING) @Column(name = "filter_field", nullable = false, length = 20) Field field,
        @Column(name = "filter_value", nullable = false, length = 120) String value) {

    public enum Field { TABLE, SOURCE }
}
