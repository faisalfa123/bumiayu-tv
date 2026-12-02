package adb

import (
	"fmt"
	"net"
	"os/exec"
	"strings"
	"sync"
	"time"
)

func ScanLocalTvIPs() []string {
	ifaces, err := net.Interfaces()
	if err != nil {
		return nil
	}
	var prefixes []string
	for _, iface := range ifaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, err := iface.Addrs()
		if err != nil {
			continue
		}
		for _, a := range addrs {
			ipNet, ok := a.(*net.IPNet)
			if !ok {
				continue
			}
			v4 := ipNet.IP.To4()
			if v4 == nil {
				continue
			}
			prefix := fmt.Sprintf("%d.%d.%d.", v4[0], v4[1], v4[2])
			prefixes = append(prefixes, prefix)
		}
	}

	var found []string
	var mu sync.Mutex
	var wg sync.WaitGroup
	sem := make(chan struct{}, 64)

	for _, p := range prefixes {
		for host := 2; host <= 254; host++ {
			ip := fmt.Sprintf("%s%d", p, host)
			wg.Add(1)
			go func(target string) {
				defer wg.Done()
				sem <- struct{}{}
				defer func() { <-sem }()
				conn, err := net.DialTimeout("tcp", target+":5555", 220*time.Millisecond)
				if err == nil {
					conn.Close()
					mu.Lock()
					found = append(found, target+":5555")
					mu.Unlock()
				}
			}(ip)
		}
	}
	wg.Wait()
	return found
}

func RunAdb(adbBin string, target string, args ...string) (string, error) {
	fullArgs := make([]string, 0, len(args)+2)
	if target != "" {
		fullArgs = append(fullArgs, "-s", target)
	}
	fullArgs = append(fullArgs, args...)
	cmd := exec.Command(adbBin, fullArgs...)
	out, err := cmd.CombinedOutput()
	return strings.TrimSpace(string(out)), err
}

func SelectApkNameForAbi(abi string) string {
	lower := strings.ToLower(abi)
	switch {
	case strings.Contains(lower, "arm64"):
		return "bumiayu-tv-arm64-v8a-64bit.apk"
	case strings.Contains(lower, "x86_64"):
		return "bumiayu-tv-x86_64-64bit.apk"
	case strings.Contains(lower, "x86"):
		return "bumiayu-tv-x86-32bit.apk"
	case strings.Contains(lower, "armeabi"):
		return "bumiayu-tv-armeabi-v7a-32bit.apk"
	default:
		return "bumiayu-tv-universal.apk"
	}
}
