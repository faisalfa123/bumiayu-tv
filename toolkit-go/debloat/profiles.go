package debloat

type Profile int

const (
	DebloatStandard Profile = iota
	DebloatExtreme
)

var ProtectedPackages = map[string]bool{
	"com.google.android.katniss":       true, // Remote Mic Bluetooth Voice Driver (Protected in BOTH modes)
	"com.xiaomi.mitv.wfd":              true, // Xiaomi Miracast Wireless Display
	"com.android.providers.settings":   true,
	"com.android.settings":             true,
	"com.android.systemui":             true,
	"com.android.bluetooth":            true,
	"com.android.inputdevices":         true,
	"com.google.android.media.effects": true,
	"com.android.providers.media":      true,
}

var StandardDisableList = []string{
	"com.duokan.videodaily",
	"com.mitv.tvhome",
	"com.mitv.tvhome.atv",
	"com.mitv.tvhome.mitvplus",
	"com.xiaomi.mitv.tvpush.tvpushservice",
	"com.xiaomi.mitv.upgrade",
	"com.mitv.screensaver",
	"com.xiaomi.screenrecorder",
	"com.mitv.gallery",
	"com.xiaomi.mimusic2",
	"com.xiaomi.mitv.handbook",
	"com.xiaomi.floatingframe",
	"com.xiaomi.stat",
	"com.xiaomi.statistic",
	"com.miui.analytics",
	"com.xiaomi.mitv.tracker",
	"com.google.android.tvlauncher",
	"com.google.android.tvrecommendations",
	"com.google.android.youtube.tv",
	"com.google.android.youtube.tvmusic",
	"com.android.vending", // Replaced by Store TV (Aptoide TV)
}

var ExtremeExtraList = []string{
	"com.google.android.gms",
	"com.google.android.gsf",
	"com.google.android.partnersetup",
	"com.google.android.feedback",
}

func BuildDisableList(mode Profile) []string {
	var raw []string
	raw = append(raw, StandardDisableList...)
	if mode == DebloatExtreme {
		raw = append(raw, ExtremeExtraList...)
	}
	out := make([]string, 0, len(raw))
	for _, pkg := range raw {
		if !ProtectedPackages[pkg] {
			out = append(out, pkg)
		}
	}
	return out
}

func BuildRestoreList() []string {
	var out []string
	out = append(out, StandardDisableList...)
	out = append(out, ExtremeExtraList...)
	return out
}
