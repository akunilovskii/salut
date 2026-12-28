package com.liskovsoft.youtubeapi.browse.v2;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Only known protocol enums can cross the boundary into private preview logs. */
final class PostReadError {
    private PostReadError() {}

    static String describe(String body) {
        String status = "UNKNOWN";
        String reason = "UNKNOWN";
        try {
            JsonObject error = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("error");
            String value = ChannelProfileParser.string(error.get("status"));
            if (value != null) switch (value) {
                case "INVALID_ARGUMENT": case "UNAUTHENTICATED": case "PERMISSION_DENIED":
                case "FAILED_PRECONDITION": case "NOT_FOUND": case "RESOURCE_EXHAUSTED":
                case "INTERNAL": case "UNAVAILABLE": case "UNIMPLEMENTED":
                    status = value;
            }
            for (String key : new String[]{"details", "errors"}) {
                JsonElement entries = error.get(key);
                if (entries == null || !entries.isJsonArray()) continue;
                for (JsonElement item : entries.getAsJsonArray()) {
                    String code = ChannelProfileParser.string(ChannelProfileParser.at(item, "reason"));
                    if (code == null) continue;
                    switch (code) {
                        case "badRequest": case "invalidParameter": case "invalidArgument":
                        case "authError": case "forbidden": case "insufficientPermissions":
                        case "youtubeSignupRequired": case "accountDelegationForbidden":
                        case "ACCESS_TOKEN_SCOPE_INSUFFICIENT": case "ACCESS_TOKEN_EXPIRED":
                        case "CREDENTIALS_MISSING": case "API_KEY_INVALID": case "SERVICE_DISABLED":
                        case "INVALID_ARGUMENT": case "CLIENT_NOT_SUPPORTED":
                            return "status=" + status + " reason=" + code;
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Unexpected JSON and non-JSON responses may contain private data.
        }
        return "status=" + status + " reason=" + reason;
    }
}
