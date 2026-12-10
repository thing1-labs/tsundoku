package org.booklore.model.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateEmailProviderRequest {
    private String name;
    private String host;
    // TSUNDOKU: the controller already validates this request (@Valid) but it had no rules, so the
    // inline edit saved port -5 and a From address "bad" (hl-67n.103.12). Null stays allowed:
    // an update leaves out what it does not change.
    @Min(1)
    @Max(65535)
    private Integer port;
    private String username;
    private String password;
    @Email // TSUNDOKU: hl-67n.103.12
    private String fromAddress;
    private Boolean auth;
    private Boolean startTls;
    private Boolean shared;
}
