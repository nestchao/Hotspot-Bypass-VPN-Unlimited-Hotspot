package main

import (
	"errors"
	"io/fs"
	"os"
	"path/filepath"
	"strings"
)

// The app itself needs no rights here: the helper asks for the password.
func hasRights() bool              { return true }
func askForRights(...string) error { return errors.New("not needed here") }
func openPage(string) error        { return errors.New("the window library can do it") }
func waitFor(int)                  {}
func cleanUp()                     {}

// startup returns what turns starting at sign-in on and off.
func startup() func(bool) error {
	own := os.Getenv("APPIMAGE")
	if own == "" {
		var err error
		if own, err = os.Executable(); err != nil {
			return nil
		}
	}
	file := startupFile()
	if file == "" {
		return nil
	}
	return func(on bool) error {
		if !on {
			if err := os.Remove(file); !errors.Is(err, fs.ErrNotExist) {
				return err
			}
			return nil
		}
		if err := os.MkdirAll(filepath.Dir(file), 0o755); err != nil {
			return err
		}
		return os.WriteFile(file, []byte(autostart(own)), 0o644)
	}
}

func startupFile() string {
	folder, err := os.UserConfigDir()
	if err != nil {
		return ""
	}
	return filepath.Join(folder, "autostart", "hotspot-bypass.desktop")
}

func startsItself() bool { _, err := os.Stat(startupFile()); return err == nil }

func autostart(program string) string {
	quoted := strings.NewReplacer(`\`, `\\\\`, `"`, `\\"`, "`", "\\\\`", "$", `\\$`, "%", "%%").Replace(program)
	return "[Desktop Entry]\nType=Application\nName=" + title + "\nExec=\"" + quoted + "\" --quiet\nIcon=hotspot-bypass\n"
}
