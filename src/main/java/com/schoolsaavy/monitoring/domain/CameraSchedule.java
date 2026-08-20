package com.schoolsaavy.monitoring.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Locale;

/**
 * {@code camera_schedules} — a weekly window during which a camera behaves a
 * certain way.
 *
 * <p>{@code day_of_week} is a lowercase-name ENUM ({@code 'monday'} …). It is held
 * as a String and converted explicitly rather than mapped by ordinal: Java's
 * {@link DayOfWeek} happens to be 1-based from Monday in the same order, and
 * relying on that coincidence would break silently if the column's value order
 * ever changed.
 */
@Entity
@Table(name = "camera_schedules")
public class CameraSchedule extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "camera_id", nullable = false)
    private SchoolCamera camera;

    @Column(name = "schedule_name", nullable = false)
    private String scheduleName;

    @Column(name = "day_of_week", nullable = false)
    private String dayOfWeek;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Convert(converter = ScheduleType.ScheduleTypeConverter.class)
    @Column(name = "schedule_type", nullable = false)
    private ScheduleType scheduleType = ScheduleType.ACTIVE;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    public CameraSchedule() {
    }

    /** The stored lowercase name as a {@link DayOfWeek}. */
    public DayOfWeek dayOfWeekValue() {
        return dayOfWeek == null ? null : DayOfWeek.valueOf(dayOfWeek.toUpperCase(Locale.ROOT));
    }

    public void setDayOfWeekValue(DayOfWeek day) {
        this.dayOfWeek = day == null ? null : day.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Whether this window covers a given day and time.
     *
     * <p>Start-inclusive, end-exclusive, so two adjacent windows cannot both claim
     * the same instant.
     *
     * <p>A window whose end is before its start covers nothing rather than wrapping
     * past midnight. The source has no wrapping concept, and inventing one would
     * change which windows apply to existing rows.
     */
    public boolean covers(DayOfWeek day, LocalTime time) {
        if (!active || dayOfWeekValue() != day) {
            return false;
        }
        if (endTime.isBefore(startTime)) {
            return false;
        }
        return !time.isBefore(startTime) && time.isBefore(endTime);
    }

    public SchoolCamera getCamera() { return camera; }

    public void setCamera(SchoolCamera camera) { this.camera = camera; }

    public String getScheduleName() { return scheduleName; }

    public void setScheduleName(String scheduleName) { this.scheduleName = scheduleName; }

    public String getDayOfWeek() { return dayOfWeek; }

    public void setDayOfWeek(String dayOfWeek) { this.dayOfWeek = dayOfWeek; }

    public LocalTime getStartTime() { return startTime; }

    public void setStartTime(LocalTime startTime) { this.startTime = startTime; }

    public LocalTime getEndTime() { return endTime; }

    public void setEndTime(LocalTime endTime) { this.endTime = endTime; }

    public boolean isActive() { return active; }

    public void setActive(boolean active) { this.active = active; }

    public ScheduleType getScheduleType() { return scheduleType; }

    public void setScheduleType(ScheduleType scheduleType) { this.scheduleType = scheduleType; }

    public String getDescription() { return description; }

    public void setDescription(String description) { this.description = description; }
}
