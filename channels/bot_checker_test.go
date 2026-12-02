package main

import "testing"

func TestGeofence403PreservedWhile404Failover(t *testing.T) {
	decision := EvaluateProbeFromUSRunner(403, true)
	if decision != KeepPrimaryStream {
		t.Fatalf("expected geo-blocked 403 Indonesian stream to be preserved, got %v", decision)
	}
	deadDecision := EvaluateProbeFromUSRunner(404, true)
	if deadDecision != DemoteToFallback {
		t.Fatalf("expected 404 stream to demote, got %v", deadDecision)
	}
	intl403 := EvaluateProbeFromUSRunner(403, false)
	if intl403 != DemoteToFallback {
		t.Fatalf("expected non-geo-exempt 403 stream to demote, got %v", intl403)
	}
}

func TestCatalogEncryptionMatchesRustFrame(t *testing.T) {
	raw := []byte(`{"version":300,"updatedAt":"2026-12-02T00:00:00Z","publicChannels":[],"adultVaultChannels":[]}`)
	blob, err := EncryptCatalogPayload(raw)
	if err != nil {
		t.Fatalf("encrypt failed: %v", err)
	}
	if len(blob) != 6+12+len(raw)+16 {
		t.Fatalf("unexpected blob length: %d", len(blob))
	}
	if string(blob[:6]) != CatalogMagic {
		t.Fatalf("unexpected magic header: %q", string(blob[:6]))
	}
}
