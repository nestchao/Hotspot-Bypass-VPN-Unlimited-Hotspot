package wifi

import "errors"

var (
	// ErrNoAdapter means that the computer has no Wi-Fi, or that it is off.
	ErrNoAdapter = errors.New("this computer's Wi-Fi is off, or it has none")
	ErrNotFound  = errors.New("the phone's Wi-Fi was not found")
	ErrPassword  = errors.New("the phone did not accept the password")
	// ErrNoPassword means that this computer does not know the network yet.
	ErrNoPassword = errors.New("the password for this Wi-Fi is not known")
)

// Phones is how the names of the networks start that phones make with Wi-Fi Direct.
const Phones = "DIRECT-"

// Look is what this computer sees around it.
type Look struct {
	Current string   // the network it is on, or ""
	Names   []string // in reach
	Unsure  bool     // the system does not say what is in reach
}
