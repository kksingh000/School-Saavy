package com.schoolsaavy.common.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.Objects;

/**
 * Base for entities that use Laravel's {@code id()} + {@code timestamps()} pair.
 *
 * <p>{@code created_at} and {@code updated_at} are nullable in the source schema
 * (Laravel declares them {@code TIMESTAMP NULL}), and rows written before those
 * columns existed can legitimately hold {@code NULL}. They are therefore mapped
 * as nullable rather than being forced non-null, which would break validation
 * against existing production data.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * Identity is based on the persisted id only. Comparing a transient entity
     * (id {@code null}) to anything but itself returns {@code false}, which keeps
     * entities safe to hold in collections across a persist.
     */
    @Override
    public final boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BaseEntity that)) {
            return false;
        }
        // Hibernate proxies subclass the entity, so compare on the mapped type.
        if (!getClass().isInstance(other) && !other.getClass().isInstance(this)) {
            return false;
        }
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public final int hashCode() {
        // Constant hash: an entity's bucket must not change when its id is
        // assigned on persist.
        return getClass().hashCode();
    }
}
