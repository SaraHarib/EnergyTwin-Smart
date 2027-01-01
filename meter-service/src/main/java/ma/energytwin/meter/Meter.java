package ma.energytwin.meter;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "meters")
public class Meter {
    @Id
    private UUID id;

    @Column(name = "external_id", nullable = false, length = 120, unique = true)
    private String externalId;

    @Column(name = "display_name", nullable = false, length = 200)
    private String displayName;

    @Column(name = "owner_subject", length = 128)
    private String ownerSubject;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Meter() {}

    public Meter(String externalId, String displayName) {
        this(externalId, displayName, null);
    }

    public Meter(String externalId, String displayName, String ownerSubject) {
        this.id = UUID.randomUUID();
        this.externalId = externalId;
        this.displayName = displayName;
        this.ownerSubject = ownerSubject;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public String getExternalId() { return externalId; }
    public String getDisplayName() { return displayName; }
    public String getOwnerSubject() { return ownerSubject; }
    public Instant getCreatedAt() { return createdAt; }

    public void assignOwner(String ownerSubject) {
        this.ownerSubject = ownerSubject;
    }
}
