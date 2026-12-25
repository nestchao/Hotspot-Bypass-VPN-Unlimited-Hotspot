package main

// Stage says how far the connection to the phone is.
type Stage string

const (
	Idle       Stage = "idle"
	Connecting Stage = "connecting"
	Connected  Stage = "connected"
	NoAnswer   Stage = "noanswer" // was connected, and the phone stopped answering
)

// Problem is why this laptop is not connected. The page has the words for each.
type Problem string

const (
	NoProblem     Problem = ""
	NoWiFi        Problem = "nowifi"    // it is off, or there is none
	NotFound      Problem = "notfound"  // the phone's Wi-Fi
	WrongPassword Problem = "password"  // or a missing one
	NoPhone       Problem = "phone"     // on its Wi-Fi, but the app there does not answer
	Elsewhere     Problem = "elsewhere" // the user picked another Wi-Fi meanwhile
	NoRights      Problem = "rights"    // of an administrator
	NoVPN         Problem = "vpn"       // anything else; see Details
)

// ShareStage says if a console can use this laptop's connection.
type ShareStage string

const (
	ShareOff      ShareStage = "off"
	ShareStarting ShareStage = "starting"
	ShareOn       ShareStage = "on"
	ShareStopping ShareStage = "stopping"
)

// The parts of connecting, in order; State.Step is one of them.
const (
	StepJoin = iota
	StepPhone
	StepVPN
	StepInternet
	stepsDone
)

// State is everything the window shows.
type State struct {
	Test      bool     `json:"test"`   // made-up data
	System    string   `json:"system"` // runtime.GOOS
	Version   string   `json:"version"`
	Newer     string   `json:"newer"` // a version that can be downloaded, or ""
	Stage     Stage    `json:"stage"`
	Step      int      `json:"step"`
	WiFi      string   `json:"wifi"`      // the phone's Wi-Fi name
	Saved     bool     `json:"saved"`     // the password for it is known
	Nearby    bool     `json:"nearby"`    // the phone's Wi-Fi is in reach
	FirstTime bool     `json:"firstTime"` // never connected: show the guide card
	Problem   Problem  `json:"problem"`   // why connecting failed, or ""
	Details   string   `json:"details"`   // of the problem, for people who can use them
	Offline   bool     `json:"offline"`   // connected, but the phone has no internet itself
	Leaving   bool     `json:"leaving"`   // disconnecting, which waits for sharing to end
	CanStart  bool     `json:"canStart"`  // Settings.Startup is possible
	Traffic   Traffic  `json:"traffic"`
	Share     Share    `json:"share"`
	Settings  Settings `json:"settings"`
	Log       []Entry  `json:"log"`
}

type Traffic struct {
	Delays  []int   `json:"delays"` // milliseconds, one per second, newest last
	Down    float64 `json:"down"`   // Mbps
	Up      float64 `json:"up"`
	Seconds int     `json:"seconds"` // since connected
}

type Share struct {
	Possible bool       `json:"possible"` // this system can share with consoles
	Stage    ShareStage `json:"stage"`
	Mode     string     `json:"mode"` // "wifi" or "cable"
	Cables   []Cable    `json:"cables"`
	Cable    string     `json:"cable"` // ID of the chosen one
	Name     string     `json:"name"`  // of the hotspot
	Password string     `json:"password"`
	Devices  int        `json:"devices"`
	Problem  string     `json:"problem"` // what Windows said, or ""
}

type Cable struct {
	ID   string `json:"id"`
	Name string `json:"name"`
}

type Settings struct {
	Startup bool   `json:"startup"` // open when the user signs in
	Auto    bool   `json:"auto"`    // connect without a click
	Theme   string `json:"theme"`   // "system", "light" or "dark"
	Address string `json:"address"`
	Port    int    `json:"port"`
	DNS     string `json:"dns"`
}

type Entry struct {
	Time string `json:"time"`
	Text string `json:"text"`
	Bad  bool   `json:"bad"`
}

// Backend does the work behind the window. Its methods return at once; results come
// through Watch.
type Backend interface {
	State() State
	Watch(func(State))
	Connect(wifi, password string) // an empty password means the saved one
	Disconnect()                   // also cancels connecting
	StartSharing(mode, cable string)
	StopSharing()
	SetSettings(Settings) // ignores the connection's addresses unless Idle
	ClearLog()
	CloseGuide()
	Newer(release string) // tells about it when it is higher than this version
	Show(scene string)    // only for test data
}
