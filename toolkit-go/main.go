package main

import (
	"bufio"
	"flag"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"

	"github.com/faisalfa123/bumiayu-tv/toolkit/adb"
	"github.com/faisalfa123/bumiayu-tv/toolkit/bundle"
	"github.com/faisalfa123/bumiayu-tv/toolkit/debloat"
)

func findAdbBinary() string {
	if path, err := exec.LookPath("adb"); err == nil {
		return path
	}
	candidates := []string{
		filepath.Join("bin", "platform-tools", "adb.exe"),
		filepath.Join("bin", "adb.exe"),
		filepath.Join(os.Getenv("LOCALAPPDATA"), "Microsoft", "WinGet", "Packages", "Google.PlatformTools_Microsoft.Winget.Source_8wekyb3d8bbwe", "platform-tools", "adb.exe"),
	}
	for _, c := range candidates {
		if _, err := os.Stat(c); err == nil {
			return c
		}
	}
	return "adb"
}

func connectTarget(adbBin string) string {
	fmt.Println("[*] Memindai jaringan Wi-Fi mencari Xiaomi TV (port 5555)...")
	found := adb.ScanLocalTvIPs()
	target := ""
	if len(found) > 0 {
		target = found[0]
		fmt.Printf("[+] TV ditemukan otomatis: %s\n", target)
	} else {
		fmt.Print("[?] Masukkan IP TV Anda (atau tekan ENTER jika memakai kabel USB): ")
		reader := bufio.NewReader(os.Stdin)
		line, _ := reader.ReadString('\n')
		ip := strings.TrimSpace(line)
		if ip != "" {
			if !strings.Contains(ip, ":") {
				ip += ":5555"
			}
			target = ip
		}
	}
	if target != "" {
		_, _ = adb.RunAdb(adbBin, "", "connect", target)
	}
	return target
}

func main() {
	action := flag.String("action", "", "menu action 1-6")
	flag.Parse()

	adbBin := findAdbBinary()
	fmt.Println("=======================================================")
	fmt.Println("       BUMIAYU TV v3.0.0 - TOOLKIT SETUP & REPAIR      ")
	fmt.Println("=======================================================")
	fmt.Println("  [1] Install Aplikasi Saja (Tanpa Debloat)")
	fmt.Println("  [2] Debloat Standar Aman + Install Paket Lengkap")
	fmt.Println("  [3] Debloat Ekstrem Tanpa Google + Install Paket Lengkap")
	fmt.Println("  [4] Update Cepat Bumiayu TV Saja (Tanpa Hapus Data)")
	fmt.Println("  [5] Siapkan Paket Flashdisk USB Offline")
	fmt.Println("  [6] Restore / Kembalikan ke Pengaturan Pabrik (6A / 6B)")
	fmt.Println("  [7] Reset PIN Brankas 18+")
	fmt.Println("=======================================================")

	choice := *action
	if choice == "" {
		fmt.Print("Pilih menu [1-7]: ")
		reader := bufio.NewReader(os.Stdin)
		line, _ := reader.ReadString('\n')
		choice = strings.TrimSpace(line)
	}

	if choice == "5" {
		fmt.Println("[*] Menyiapkan folder USB_OFFLINE_PACK...")
		_ = bundle.EnsureFile(filepath.Join("USB_OFFLINE_PACK", "bumiayu-tv-armeabi-v7a-32bit.apk"), bundle.BumiayuReleaseBase+"bumiayu-tv-armeabi-v7a-32bit.apk")
		_ = bundle.EnsureFile(filepath.Join("USB_OFFLINE_PACK", "TizenTubeCobalt.apk"), bundle.TizenTubeUrl)
		_ = bundle.EnsureFile(filepath.Join("USB_OFFLINE_PACK", "AptoideTV.apk"), bundle.AptoideTvUrl)
		fmt.Println("[+] Selesai! Salin folder USB_OFFLINE_PACK ke Flashdisk Anda.")
		return
	}

	target := connectTarget(adbBin)
	run := func(args ...string) (string, error) {
		return adb.RunAdb(adbBin, target, args...)
	}

	switch choice {
	case "1", "2", "3", "4":
		abi, _ := run("shell", "getprop", "ro.product.cpu.abi")
		apkName := adb.SelectApkNameForAbi(abi)
		apkPath := filepath.Join("apk", apkName)
		if _, err := os.Stat(apkPath); err != nil {
			_ = bundle.EnsureFile(apkPath, bundle.BumiayuReleaseBase+apkName)
		}
		fmt.Printf("[*] Memasang Bumiayu TV (%s)...\n", apkName)
		if err := adb.InstallApkHandlingSignatureMismatch(run, "com.bumiayu.tvlauncher", apkPath); err != nil {
			fmt.Printf("[-] Gagal: %v\n", err)
		} else {
			fmt.Println("[+] Bumiayu TV v3.0.0 berhasil terpasang!")
		}
		if choice != "4" {
			tizenPath := filepath.Join("apk", "TizenTubeCobalt.apk")
			_ = bundle.EnsureFile(tizenPath, bundle.TizenTubeUrl)
			_ = adb.InstallApkHandlingSignatureMismatch(run, "io.gh.reisxd.tizentube.cobalt", tizenPath)

			aptoidePath := filepath.Join("apk", "AptoideTV.apk")
			_ = bundle.EnsureFile(aptoidePath, bundle.AptoideTvUrl)
			_ = adb.InstallApkHandlingSignatureMismatch(run, "cm.aptoide.pt.tv", aptoidePath)
		}
		if choice == "2" || choice == "3" {
			mode := debloat.DebloatStandard
			if choice == "3" {
				mode = debloat.DebloatExtreme
			}
			for _, pkg := range debloat.BuildDisableList(mode) {
				_, _ = run("shell", "pm", "disable-user", "--user", "0", pkg)
			}
			fmt.Println("[+] Debloat selesai (Driver Mic Remote & Miracast tetap aman).")
		}
		adb.ApplyTvPermissionsAndAnimations(run)
		_, _ = run("shell", "am", "start", "-n", "com.bumiayu.tvlauncher/.MainActivity")
	case "6", "6A", "6B":
		fmt.Println("  [6A] Pulihkan Bawaan Tanpa Hapus Bumiayu TV")
		fmt.Println("  [6B] Kembalikan 100% Murni Pabrik (Copot Semua)")
		fmt.Print("Pilih [6A atau 6B]: ")
		reader := bufio.NewReader(os.Stdin)
		sub, _ := reader.ReadString('\n')
		sub = strings.ToUpper(strings.TrimSpace(sub))
		for _, pkg := range debloat.BuildRestoreList() {
			_, _ = run("shell", "pm", "enable", pkg)
		}
		_, _ = run("shell", "settings", "put", "global", "window_animation_scale", "1")
		_, _ = run("shell", "settings", "put", "global", "transition_animation_scale", "1")
		_, _ = run("shell", "settings", "put", "global", "animator_duration_scale", "1")
		if sub == "6B" {
			_, _ = run("uninstall", "com.bumiayu.tvlauncher")
			_, _ = run("uninstall", "io.gh.reisxd.tizentube.cobalt")
			_, _ = run("uninstall", "cm.aptoide.pt.tv")
		}
		fmt.Println("[+] Pemulihan TV selesai.")
	case "7":
		_, _ = run("shell", "rm", "-f", "/data/data/com.bumiayu.tvlauncher/shared_prefs/bumiayu_vault_auth.xml")
		_, _ = run("shell", "am", "force-stop", "com.bumiayu.tvlauncher")
		fmt.Println("[+] PIN Brankas 18+ berhasil di-reset.")
	}
}
