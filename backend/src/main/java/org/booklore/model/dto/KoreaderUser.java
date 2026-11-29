package org.booklore.model.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class KoreaderUser {
    private Long id;
    private String username;
    // TSUNDOKU: neither goes to the browser; the MD5 is all the sync protocol needs to log in (hl-67n.14)
    @JsonIgnore
    private String password;
    @JsonIgnore
    private String passwordMD5;
    private boolean syncEnabled;
}
