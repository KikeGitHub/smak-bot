package com.smakbot.core.infrastructure.adapter.in.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Payload de mensaje entrante desde el Widget Web.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatMessageRequest {

    private String tenantId;
    private String sessionId;

    @NotBlank(message = "El mensaje no puede estar vacío")
    @Size(max = 600, message = "El mensaje no puede superar los 600 caracteres")
    private String message;

    private LocationPayload location;
    private AttributionPayload attribution;

    public ChatMessageRequest() {
    }

    public ChatMessageRequest(String message, LocationPayload location) {
        this.message = message;
        this.location = location;
    }

    public String getTenantId() {
        return tenantId;
    }

    public void setTenantId(String tenantId) {
        this.tenantId = tenantId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public LocationPayload getLocation() {
        return location;
    }

    public void setLocation(LocationPayload location) {
        this.location = location;
    }

    public AttributionPayload getAttribution() {
        return attribution;
    }

    public void setAttribution(AttributionPayload attribution) {
        this.attribution = attribution;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AttributionPayload {
        private String utmSource;
        private String utmMedium;
        private String utmCampaign;
        private String utmContent;
        private String utmTerm;
        private String landingPage;
        private String referrer;
        private String fbclid;
        private String gclid;

        public String getUtmSource() { return utmSource; }
        public void setUtmSource(String utmSource) { this.utmSource = utmSource; }
        public String getUtmMedium() { return utmMedium; }
        public void setUtmMedium(String utmMedium) { this.utmMedium = utmMedium; }
        public String getUtmCampaign() { return utmCampaign; }
        public void setUtmCampaign(String utmCampaign) { this.utmCampaign = utmCampaign; }
        public String getUtmContent() { return utmContent; }
        public void setUtmContent(String utmContent) { this.utmContent = utmContent; }
        public String getUtmTerm() { return utmTerm; }
        public void setUtmTerm(String utmTerm) { this.utmTerm = utmTerm; }
        public String getLandingPage() { return landingPage; }
        public void setLandingPage(String landingPage) { this.landingPage = landingPage; }
        public String getReferrer() { return referrer; }
        public void setReferrer(String referrer) { this.referrer = referrer; }
        public String getFbclid() { return fbclid; }
        public void setFbclid(String fbclid) { this.fbclid = fbclid; }
        public String getGclid() { return gclid; }
        public void setGclid(String gclid) { this.gclid = gclid; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class LocationPayload {
        private Double lat;
        private Double lng;
        private String address;

        public LocationPayload() {
        }

        public LocationPayload(Double lat, Double lng, String address) {
            this.lat = lat;
            this.lng = lng;
            this.address = address;
        }

        public Double getLat() {
            return lat;
        }

        public void setLat(Double lat) {
            this.lat = lat;
        }

        public Double getLng() {
            return lng;
        }

        public void setLng(Double lng) {
            this.lng = lng;
        }

        public String getAddress() {
            return address;
        }

        public void setAddress(String address) {
            this.address = address;
        }
    }
}
