package com.srehub.incident;

public enum IncidentStatus {
    /** Alarm geldi, henuz kimse ustlenmedi */
    OPEN,
    /** Bir muhendis olayi ustlendi */
    ACKNOWLEDGED,
    /** Alarm cozuldu (Alertmanager "resolved" gonderdi veya manuel kapatildi) */
    RESOLVED
}
