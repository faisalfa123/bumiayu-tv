package main

import (
	"errors"
	"slices"
	"strings"
	"testing"

	"github.com/faisalfa123/bumiayu-tv/toolkit/adb"
	"github.com/faisalfa123/bumiayu-tv/toolkit/debloat"
)

func TestVoiceDriverAndMiracastProtectedInBothDebloatModes(t *testing.T) {
	for _, mode := range []debloat.Profile{debloat.DebloatStandard, debloat.DebloatExtreme} {
		pkgs := debloat.BuildDisableList(mode)
		if slices.Contains(pkgs, "com.google.android.katniss") {
			t.Fatalf("voice driver must remain protected in mode %v", mode)
		}
		if slices.Contains(pkgs, "com.xiaomi.mitv.wfd") {
			t.Fatalf("miracast must remain protected in mode %v", mode)
		}
	}
}

func TestInstallAPKHandlesSignatureMismatchCleanly(t *testing.T) {
	var calls []string
	attempt := 0
	mockRun := func(args ...string) (string, error) {
		calls = append(calls, strings.Join(args, " "))
		if args[0] == "install" && attempt == 0 {
			attempt++
			return "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match]", errors.New("exit 1")
		}
		return "Success", nil
	}

	if err := adb.InstallApkHandlingSignatureMismatch(mockRun, "com.bumiayu.tvlauncher", "apk/v3.apk"); err != nil {
		t.Fatalf("expected clean reinstall recovery, got error: %v", err)
	}
	if len(calls) != 3 {
		t.Fatalf("expected 3 adb commands (install -r, uninstall, install), got %d: %v", len(calls), calls)
	}
	if calls[1] != "uninstall com.bumiayu.tvlauncher" {
		t.Fatalf("expected clean uninstall step, got: %s", calls[1])
	}
}
