package com.schoolsaavy.media.repository;

import com.schoolsaavy.media.domain.GalleryMedia;
import com.schoolsaavy.media.domain.MediaType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * {@code gallery_media}.
 *
 * <p>No {@code school_id} on the table; tenancy is reached through the album, so
 * every lookup joins rather than trusting the uploader.
 */
public interface GalleryMediaRepository extends JpaRepository<GalleryMedia, Long> {

    /** Scoped through the album, so one school cannot fetch another's media. */
    @EntityGraph(attributePaths = {"album", "uploadedBy"})
    @Query("""
           select m from GalleryMedia m
           where m.id = :id and m.album.id = :albumId and m.album.school.id = :schoolId
           """)
    Optional<GalleryMedia> findInAlbum(@Param("id") Long id,
                                       @Param("albumId") Long albumId,
                                       @Param("schoolId") Long schoolId);

    @EntityGraph(attributePaths = {"uploadedBy"})
    @Query("""
           select m from GalleryMedia m
           where m.album.id = :albumId
             and (:type is null or m.type = :type)
             and m.status = com.schoolsaavy.media.domain.MediaStatus.ACTIVE
           order by m.sortOrder asc, m.id asc
           """)
    Page<GalleryMedia> findInAlbum(@Param("albumId") Long albumId,
                                   @Param("type") MediaType type,
                                   Pageable pageable);

    /**
     * Bumps the view counter without loading the row.
     *
     * <p>A targeted UPDATE rather than read-modify-write: two parents opening the
     * same photo at once would otherwise both read the same count and one
     * increment would be lost.
     */
    @Modifying
    @Query("update GalleryMedia m set m.viewsCount = m.viewsCount + 1 where m.id = :id")
    int incrementViews(@Param("id") Long id);

    @Modifying
    @Query("update GalleryMedia m set m.downloadsCount = m.downloadsCount + 1 where m.id = :id")
    int incrementDownloads(@Param("id") Long id);

    @Query("select coalesce(max(m.sortOrder), 0) from GalleryMedia m where m.album.id = :albumId")
    int highestSortOrder(@Param("albumId") Long albumId);

    long countByAlbumId(Long albumId);

    /**
     * Photo count for a school, reached through the album.
     *
     * <p>{@code gallery_media} carries no {@code school_id}, so this joins rather
     * than trusting the uploader's own school.
     */
    @Query("""
           select count(m) from GalleryMedia m
           where m.album.school.id = :schoolId
             and m.type = com.schoolsaavy.media.domain.MediaType.PHOTO
           """)
    long countPhotosForSchool(@Param("schoolId") Long schoolId);

    @Query("""
           select count(m) from GalleryMedia m
           where m.album.school.id = :schoolId
             and m.type = com.schoolsaavy.media.domain.MediaType.VIDEO
           """)
    long countVideosForSchool(@Param("schoolId") Long schoolId);

    /** Total bytes stored by a school. Zero rather than null when empty. */
    @Query("""
           select coalesce(sum(m.fileSize), 0) from GalleryMedia m
           where m.album.school.id = :schoolId
           """)
    long storageUsedForSchool(@Param("schoolId") Long schoolId);
}
