package adb

import (
	"fmt"
	"strings"
)

type RunnerFunc func(args ...string) (string, error)

func InstallApkHandlingSignatureMismatch(run RunnerFunc, pkgName string, apkPath string) error {
	out, err := run("install", "-r", apkPath)
	if err == nil && strings.Contains(out, "Success") {
		return nil
	}
	if strings.Contains(out, "INSTALL_FAILED_UPDATE_INCOMPATIBLE") || strings.Contains(out, "signatures do not match") {
		_, _ = run("uninstall", pkgName)
		out2, err2 := run("install", apkPath)
		if err2 != nil || !strings.Contains(out2, "Success") {
			return fmt.Errorf("reinstall failed after uninstall: %v (%s)", err2, out2)
		}
		return nil
	}
	return fmt.Errorf("adb install failed: %v (%s)", err, out)
}

func ApplyTvPermissionsAndAnimations(run RunnerFunc) {
	_, _ = run("shell", "settings", "put", "global", "window_animation_scale", "1")
	_, _ = run("shell", "settings", "put", "global", "transition_animation_scale", "1")
	_, _ = run("shell", "settings", "put", "global", "animator_duration_scale", "1")

	_, _ = run("shell", "appops", "set", "com.bumiayu.tvlauncher", "SYSTEM_ALERT_WINDOW", "allow")
	_, _ = run("shell", "appops", "set", "com.bumiayu.tvlauncher", "REQUEST_INSTALL_PACKAGES", "allow")
	_, _ = run("shell", "appops", "set", "cm.aptoide.pt.tv", "REQUEST_INSTALL_PACKAGES", "allow")

	curAcc, _ := run("shell", "settings", "get", "secure", "enabled_accessibility_services")
	svc := "com.bumiayu.tvlauncher/com.bumiayu.tvlauncher.service.BumiayuKeyService"
	if !strings.Contains(curAcc, svc) {
		nextAcc := svc
		if curAcc != "" && curAcc != "null" {
			nextAcc = curAcc + ":" + svc
		}
		_, _ = run("shell", "settings", "put", "secure", "enabled_accessibility_services", nextAcc)
		_, _ = run("shell", "settings", "put", "secure", "accessibility_enabled", "1")
	}
}
