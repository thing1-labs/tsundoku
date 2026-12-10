package org.booklore.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmailProviderV2 {
    private Long id;
    private Long userId;
    private String name;
    private String host;
    private Integer port;
    private String username;
    private String fromAddress;
    private Boolean auth;
    private Boolean startTls;
    private Boolean defaultProvider;
    private Boolean shared;
    // TSUNDOKU: the password itself is never sent; the card showed "********" even when none was
    // set (hl-67n.103.13).
    private Boolean passwordSet;
}
