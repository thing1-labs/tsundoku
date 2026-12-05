package org.booklore.model.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Data;
import org.booklore.model.enums.BookFileType;
import org.booklore.tsundoku.security.ServerPaths;
import org.booklore.util.ArchiveUtils;
import tools.jackson.databind.annotation.JsonSerialize;

import java.time.Instant;

@Builder
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class BookFile {
    private Long id;
    private Long bookId;
    private String fileName;
    @JsonSerialize(using = ServerPaths.FullPath.class) // TSUNDOKU hl-67n.75
    private String filePath;
    @JsonSerialize(using = ServerPaths.SubPath.class)
    private String fileSubPath;
    private boolean isBook;
    private boolean folderBased;
    private BookFileType bookType;
    private ArchiveUtils.ArchiveType archiveType;
    private Long fileSizeKb;
    private String extension;
    private String description;
    private Instant addedOn;
}