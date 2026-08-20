package com.schoolsaavy.media.repository;

import com.schoolsaavy.media.domain.AlbumStatus;
import com.schoolsaavy.media.domain.GalleryAlbum;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** {@code gallery_albums}. */
public interface GalleryAlbumRepository extends JpaRepository<GalleryAlbum, Long> {

    @EntityGraph(attributePaths = {"classRoom", "createdBy", "event"})
    Optional<GalleryAlbum> findByIdAndSchoolId(Long id, Long schoolId);

    @EntityGraph(attributePaths = {"classRoom", "createdBy"})
    @Query("""
           select a from GalleryAlbum a
           where a.school.id = :schoolId
             and (:classId is null or a.classRoom.id = :classId)
             and (:academicYearId is null or a.academicYear.id = :academicYearId)
             and (:eventId is null or a.event.id = :eventId)
             and (:status is null or a.status = :status)
           order by a.eventDate desc, a.id desc
           """)
    Page<GalleryAlbum> search(@Param("schoolId") Long schoolId,
                              @Param("classId") Long classId,
                              @Param("academicYearId") Long academicYearId,
                              @Param("eventId") Long eventId,
                              @Param("status") AlbumStatus status,
                              Pageable pageable);

    /**
     * Albums a parent may see — active, public, and for a class one of their
     * children is enrolled in.
     *
     * <p>Both flags are required: {@code is_public} is the album author's choice,
     * {@code status} is its lifecycle. An archived album stays hidden even if
     * public.
     */
    @EntityGraph(attributePaths = {"classRoom"})
    @Query("""
           select a from GalleryAlbum a
           where a.school.id = :schoolId
             and a.classRoom.id in :classIds
             and a.publicAlbum = true
             and a.status = com.schoolsaavy.media.domain.AlbumStatus.ACTIVE
           order by a.eventDate desc, a.id desc
           """)
    Page<GalleryAlbum> findVisibleToParent(@Param("schoolId") Long schoolId,
                                           @Param("classIds") Collection<Long> classIds,
                                           Pageable pageable);

    /**
     * Recomputes the denormalised media counter from the rows themselves.
     *
     * <p>Used after upload and delete rather than incrementing in memory, so the
     * counter cannot drift from reality when two uploads race.
     */
    @Modifying
    @Query("""
           update GalleryAlbum a
           set a.mediaCount = (select count(m) from GalleryMedia m where m.album.id = a.id)
           where a.id = :albumId
           """)
    int refreshMediaCount(@Param("albumId") Long albumId);

    @Query("select count(a) from GalleryAlbum a where a.school.id = :schoolId")
    long countForSchool(@Param("schoolId") Long schoolId);

    /**
     * Classes that actually have at least one album.
     *
     * <p>The source's {@code whereHas('galleryAlbums')}, as an {@code exists}. Used
     * to populate a filter dropdown, so listing classes with nothing to show would
     * be worse than a short list.
     */
    @Query("""
           select c.id as id, c.name as name, c.section as section
           from ClassRoom c
           where c.school.id = :schoolId
             and exists (select 1 from GalleryAlbum a where a.classRoom.id = c.id)
           order by c.name asc, c.section asc
           """)
    List<ClassWithAlbums> findClassesWithAlbums(@Param("schoolId") Long schoolId);

    /** Events that have at least one album. */
    @Query("""
           select e.id as id, e.title as title, e.type as type, e.eventDate as eventDate
           from Event e
           where e.school.id = :schoolId
             and e.deletedAt is null
             and exists (select 1 from GalleryAlbum a where a.event.id = e.id)
           order by e.eventDate desc
           """)
    List<EventWithAlbums> findEventsWithAlbums(@Param("schoolId") Long schoolId);

    interface ClassWithAlbums {
        Long getId();

        String getName();

        String getSection();
    }

    interface EventWithAlbums {
        Long getId();

        String getTitle();

        /** The enum, not a String — {@code Event.type} is mapped as one. */
        com.schoolsaavy.communication.domain.EventType getType();

        java.time.LocalDate getEventDate();
    }
}
