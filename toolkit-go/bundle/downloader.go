package bundle

import (
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"time"
)

const (
	BumiayuReleaseBase = "https://github.com/faisalfa123/bumiayu-tv/releases/latest/download/"
	TizenTubeUrl       = "https://github.com/reisxd/TizenTubeCobalt/releases/latest/download/cobalt-arm.apk"
	AptoideTvUrl       = "https://pool.apk.aptoide.com/carolyne-silva/cm-aptoidetv-pt-542-72049303-6212d8ef0991eaf05b32f8f0141dadb8.apk"
)

func EnsureFile(destPath string, url string) error {
	if info, err := os.Stat(destPath); err == nil && info.Size() > 100*1024 {
		return nil
	}
	if err := os.MkdirAll(filepath.Dir(destPath), 0755); err != nil {
		return err
	}
	client := &http.Client{Timeout: 60 * time.Second}
	req, err := http.NewRequest("GET", url, nil)
	if err != nil {
		return err
	}
	req.Header.Set("User-Agent", "BumiayuToolkit/3.0")
	resp, err := client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return fmt.Errorf("download %s returned HTTP %d", url, resp.StatusCode)
	}
	tmp := destPath + ".tmp"
	f, err := os.Create(tmp)
	if err != nil {
		return err
	}
	_, copyErr := io.Copy(f, resp.Body)
	f.Close()
	if copyErr != nil {
		_ = os.Remove(tmp)
		return copyErr
	}
	return os.Rename(tmp, destPath)
}
