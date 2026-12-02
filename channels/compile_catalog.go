package main

import (
	"crypto/rand"
	"crypto/tls"
	"encoding/hex"
	"encoding/json"
	"flag"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/chacha20poly1305"
)

const (
	CatalogMagic  = "BMYV3\x01"
	CatalogKeyHex = "42756d6961797554565f76335f4e65787447656e5f5365637265744b65793236"
)

type ProbeDecision int

const (
	KeepPrimaryStream ProbeDecision = iota
	DemoteToFallback
)

type StreamSource struct {
	URL           string `json:"url"`
	Format        string `json:"format"`
	UserAgent     string `json:"userAgent,omitempty"`
	Referer       string `json:"referer,omitempty"`
	Origin        string `json:"origin,omitempty"`
	ClearKeyID    string `json:"clearKeyId,omitempty"`
	ClearKeyValue string `json:"clearKeyValue,omitempty"`
	UseLocalRelay *bool  `json:"useLocalRelay,omitempty"`
}

type Channel struct {
	ID              string         `json:"id"`
	Number          uint32         `json:"number"`
	Name            string         `json:"name"`
	Category        string         `json:"category"`
	GroupTitle      string         `json:"groupTitle"`
	LogoKey         string         `json:"logoKey"`
	IsFixedTop10    bool           `json:"isFixedTop10"`
	IsAdult         bool           `json:"isAdult"`
	Sources         []StreamSource `json:"sources"`
	Status          string         `json:"status"`
	ActiveServerIdx int            `json:"activeServerIdx"`
}

type CatalogPayload struct {
	Version            uint32    `json:"version"`
	UpdatedAt          string    `json:"updatedAt"`
	PublicChannels     []Channel `json:"publicChannels"`
	AdultVaultChannels []Channel `json:"adultVaultChannels"`
}

func EvaluateProbeFromUSRunner(statusCode int, isIndonesianGeoStream bool) ProbeDecision {
	if statusCode == 200 || statusCode == 206 || statusCode == 302 {
		return KeepPrimaryStream
	}
	if statusCode == 403 && isIndonesianGeoStream {
		return KeepPrimaryStream
	}
	return DemoteToFallback
}

func EncryptCatalogPayload(jsonBytes []byte) ([]byte, error) {
	keyBytes, err := hex.DecodeString(CatalogKeyHex)
	if err != nil {
		return nil, err
	}
	aead, err := chacha20poly1305.New(keyBytes)
	if err != nil {
		return nil, err
	}
	nonce := make([]byte, chacha20poly1305.NonceSize)
	if _, err := io.ReadFull(rand.Reader, nonce); err != nil {
		return nil, err
	}
	sealed := aead.Seal(nil, nonce, jsonBytes, nil)

	out := make([]byte, 0, len(CatalogMagic)+len(nonce)+len(sealed))
	out = append(out, []byte(CatalogMagic)...)
	out = append(out, nonce...)
	out = append(out, sealed...)
	return out, nil
}

func probeURL(client *http.Client, src StreamSource) int {
	req, err := http.NewRequest("HEAD", src.URL, nil)
	if err != nil {
		return 0
	}
	ua := src.UserAgent
	if ua == "" {
		ua = "BumiayuTV/3.0"
	}
	req.Header.Set("User-Agent", ua)
	if src.Referer != "" {
		req.Header.Set("Referer", src.Referer)
	}
	resp, err := client.Do(req)
	if err == nil {
		resp.Body.Close()
		if resp.StatusCode != 405 && resp.StatusCode != 501 {
			return resp.StatusCode
		}
	}

	reqGet, err := http.NewRequest("GET", src.URL, nil)
	if err != nil {
		return 0
	}
	reqGet.Header.Set("User-Agent", ua)
	reqGet.Header.Set("Range", "bytes=0-1023")
	if src.Referer != "" {
		reqGet.Header.Set("Referer", src.Referer)
	}
	respGet, err := client.Do(reqGet)
	if err != nil {
		return 0
	}
	respGet.Body.Close()
	return respGet.StatusCode
}

func runHealthBot(payload *CatalogPayload) {
	client := &http.Client{
		Timeout: 6 * time.Second,
		Transport: &http.Transport{
			TLSClientConfig: &tls.Config{InsecureSkipVerify: true},
		},
	}

	var wg sync.WaitGroup
	sem := make(chan struct{}, 16)
	var mu sync.Mutex
	rotated := 0

	for i := range payload.PublicChannels {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			sem <- struct{}{}
			defer func() { <-sem }()

			ch := &payload.PublicChannels[idx]
			if len(ch.Sources) <= 1 {
				return
			}
			isGeo := ch.Category == "nasional" || ch.Category == "daerah"
			primaryCode := probeURL(client, ch.Sources[0])
			if EvaluateProbeFromUSRunner(primaryCode, isGeo) == KeepPrimaryStream {
				return
			}

			for alt := 1; alt < len(ch.Sources); alt++ {
				altCode := probeURL(client, ch.Sources[alt])
				if altCode == 200 || altCode == 206 || altCode == 302 {
					mu.Lock()
					ch.Sources[0], ch.Sources[alt] = ch.Sources[alt], ch.Sources[0]
					rotated++
					mu.Unlock()
					return
				}
			}
		}(i)
	}
	wg.Wait()
	payload.UpdatedAt = time.Now().UTC().Format(time.RFC3339)
	payload.Version++
	fmt.Printf("Daily bot health check complete. Rotated %d channel(s) to live fallback.\n", rotated)
}

func main() {
	masterPath := flag.String("input", filepath.Join("channels", "master_channels.json"), "input master JSON")
	outAsset := flag.String("out-asset", filepath.Join("tv-hub-android", "app", "src", "main", "assets", "catalog.bin"), "output encrypted asset")
	outRepo := flag.String("out-repo", filepath.Join("channels", "catalog.bin"), "output encrypted repo catalog")
	botMode := flag.Bool("bot", false, "run daily link health bot before compiling")
	flag.Parse()

	if _, err := os.Stat(*masterPath); os.IsNotExist(err) {
		alt := "master_channels.json"
		if _, err2 := os.Stat(alt); err2 == nil {
			*masterPath = alt
			*outAsset = filepath.Join("..", "tv-hub-android", "app", "src", "main", "assets", "catalog.bin")
			*outRepo = "catalog.bin"
		}
	}

	raw, err := os.ReadFile(*masterPath)
	if err != nil {
		fmt.Fprintf(os.Stderr, "failed reading %s: %v\n", *masterPath, err)
		os.Exit(1)
	}

	var payload CatalogPayload
	if err := json.Unmarshal(raw, &payload); err != nil {
		fmt.Fprintf(os.Stderr, "invalid catalog JSON: %v\n", err)
		os.Exit(1)
	}

	if *botMode {
		runHealthBot(&payload)
		updatedJSON, err := json.MarshalIndent(&payload, "", "  ")
		if err == nil {
			_ = os.WriteFile(*masterPath, updatedJSON, 0644)
		}
	}

	compactJSON, err := json.Marshal(&payload)
	if err != nil {
		fmt.Fprintf(os.Stderr, "marshal failed: %v\n", err)
		os.Exit(1)
	}

	encrypted, err := EncryptCatalogPayload(compactJSON)
	if err != nil {
		fmt.Fprintf(os.Stderr, "encrypt failed: %v\n", err)
		os.Exit(1)
	}

	for _, target := range []string{*outAsset, *outRepo} {
		if strings.TrimSpace(target) == "" {
			continue
		}
		if err := os.MkdirAll(filepath.Dir(target), 0755); err != nil {
			fmt.Fprintf(os.Stderr, "mkdir failed: %v\n", err)
			os.Exit(1)
		}
		if err := os.WriteFile(target, encrypted, 0644); err != nil {
			fmt.Fprintf(os.Stderr, "write %s failed: %v\n", target, err)
			os.Exit(1)
		}
	}

	fmt.Printf("Compiled catalog v%d: %d public channels, %d vault channels (%d bytes encrypted)\n",
		payload.Version, len(payload.PublicChannels), len(payload.AdultVaultChannels), len(encrypted))
}
