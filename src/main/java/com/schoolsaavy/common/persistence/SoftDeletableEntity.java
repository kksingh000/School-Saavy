package com.schoolsaavy.common.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;

import java.time.Instant;

/**
 * Base for the ~15 tables carrying Laravel's {@code SoftDeletes} trait.
 *
 * <p>Subclasses must additionally declare, on the concrete entity:
 * <pre>{@code
 * @SQLDelete(sql = "UPDATE <table> SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
 * @SQLRestriction("deleted_at IS NULL")
 * }</pre>
 * Those annotations take a literal table name and so cannot be inherited from a
 * mapped superclass.
 *
 * <p>Together they reproduce Eloquent's behaviour: {@code delete()} stamps
 * {@code deleted_at} instead of removing the row, and every query implicitly
 * filters soft-deleted rows out. Retrieving them (Eloquent's
 * {@code withTrashed()}) requires a native query, since {@code @SQLRestriction}
 * cannot be disabled per-query.
 */
@MappedSuperclass
public abstract class SoftDeletableEntity extends BaseEntity {

    @Column(name = "deleted_at")
    private Instant deletedAt;

    public Instant getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Instant deletedAt) {
        this.deletedAt = deletedAt;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }
}
