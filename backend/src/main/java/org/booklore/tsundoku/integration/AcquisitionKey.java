package org.booklore.tsundoku.integration;

import lombok.*;

import java.io.Serializable;

/** A book and the format reported on; the format is empty for a report that named none. */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class AcquisitionKey implements Serializable {
    private String catalogId;
    private String format;
}
