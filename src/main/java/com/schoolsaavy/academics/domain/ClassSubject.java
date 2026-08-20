package com.schoolsaavy.academics.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * {@code class_subject} — which subjects a class is taught.
 *
 * <p>A pure join carrying only timestamps and a surrogate id, so it could have
 * been a {@code @ManyToMany}. It is modelled as an entity for consistency with
 * {@link ClassStudent} and because the assign/unassign endpoints operate on the
 * link directly.
 *
 * <p>Unique on {@code (class_id, subject_id)}. Note there is no
 * {@code academic_year_id}: the subject list is not versioned per year, so
 * changing it retroactively alters what past years appear to have taught.
 */
@Entity
@Table(name = "class_subject")
public class ClassSubject extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_id", nullable = false)
    private ClassRoom classRoom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subject_id", nullable = false)
    private Subject subject;

    public ClassSubject() {
        // JPA
    }

    public ClassRoom getClassRoom() { return classRoom; }
    public void setClassRoom(ClassRoom classRoom) { this.classRoom = classRoom; }

    public Subject getSubject() { return subject; }
    public void setSubject(Subject subject) { this.subject = subject; }
}
