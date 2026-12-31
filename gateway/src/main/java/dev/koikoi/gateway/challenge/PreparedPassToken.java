package dev.koikoi.gateway.challenge;

record PreparedPassToken(String value, String id, String bindingHash, int expiresIn) {
}
