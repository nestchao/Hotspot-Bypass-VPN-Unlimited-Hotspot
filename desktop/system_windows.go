package main

import (
	"encoding/xml"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"syscall"
	"time"
	"unicode/utf16"

	"golang.org/x/sys/windows"
)

// hasRights tells whether this program may change the network.
func hasRights() bool { return windows.GetCurrentProcessToken().IsElevated() }

// askForRights starts the program again as administrator; Windows asks the user. The new one
// waits until this one has ended.
func askForRights(args ...string) error {
	own, err := os.Executable()
	if err != nil {
		return err
	}
	args = append(args, fmt.Sprintf("--wait=%d", os.Getpid()))
	return windows.ShellExecute(0, windows.StringToUTF16Ptr("runas"), windows.StringToUTF16Ptr(own),
		windows.StringToUTF16Ptr(windows.ComposeCommandLine(args)), nil, windows.SW_SHOWNORMAL)
}

// cleanUp forgets settings of the page's browser that come from outside. Any program can set
// them for the user, and one of them names the browser to start, here as administrator.
func cleanUp() {
	if !hasRights() {
		return
	}
	for _, e := range os.Environ() {
		if name, _, _ := strings.Cut(e, "="); strings.HasPrefix(strings.ToUpper(name), "WEBVIEW2_") {
			os.Unsetenv(name)
		}
	}
}

// openPage opens a web page in the user's browser. This app runs as administrator, and the browser
// should not: Explorer passes the page on to the one that runs as the user.
func openPage(address string) error {
	folder, err := windows.GetSystemWindowsDirectory()
	if err != nil {
		return err
	}
	c := exec.Command(filepath.Join(folder, "explorer.exe"), address)
	if err := c.Start(); err != nil {
		return err
	}
	go c.Wait()
	return nil
}

func waitFor(pid int) {
	if p, err := windows.OpenProcess(windows.SYNCHRONIZE, false, uint32(pid)); err == nil {
		windows.WaitForSingleObject(p, uint32((10 * time.Second).Milliseconds()))
		windows.CloseHandle(p)
	}
}

// startup returns what turns starting with Windows on and off. The task runs as administrator
// without a question, so it must not be possible for other programs to replace its file: only
// an installed app, in Program Files, can do this.
func startup() func(bool) error {
	own, err := os.Executable()
	if err != nil {
		return nil
	}
	programs, err := windows.KnownFolderPath(windows.FOLDERID_ProgramFiles, 0)
	if err != nil || !inside(programs, own) || !hasRights() {
		return nil
	}
	return func(on bool) error {
		if !on {
			return tasks("/delete", "/tn", title, "/f")
		}
		me, err := windows.GetCurrentProcessToken().GetTokenUser()
		if err != nil {
			return err
		}
		// A new folder in the administrators' own one, so that nobody else can change the file in between.
		folder, err := os.MkdirTemp(filepath.Dir(own), "task")
		if err != nil {
			return err
		}
		defer os.RemoveAll(folder)
		file := filepath.Join(folder, "task.xml")
		if err := os.WriteFile(file, unicode(task(own, me.User.Sid.String())), 0o600); err != nil {
			return err
		}
		return tasks("/create", "/tn", title, "/xml", file, "/f")
	}
}

func startsItself() bool { return tasks("/query", "/tn", title) == nil }

func inside(folder, path string) bool {
	rest, err := filepath.Rel(folder, path)
	return err == nil && !strings.HasPrefix(rest, "..") && !filepath.IsAbs(rest)
}

func tasks(args ...string) error {
	system, err := windows.GetSystemDirectory()
	if err != nil {
		return err
	}
	c := exec.Command(filepath.Join(system, "schtasks.exe"), args...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	if err := c.Run(); err != nil {
		return errors.New("Windows did not accept the task")
	}
	return nil
}

// task is for the Task Scheduler: at sign-in, as administrator, also on battery, without an end.
func task(program, user string) string {
	escape := func(s string) string { var b strings.Builder; xml.EscapeText(&b, []byte(s)); return b.String() }
	return `<?xml version="1.0" encoding="UTF-16"?>
<Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
<Triggers><LogonTrigger><UserId>` + user + `</UserId></LogonTrigger></Triggers>
<Principals><Principal id="user"><UserId>` + user + `</UserId><LogonType>InteractiveToken</LogonType><RunLevel>HighestAvailable</RunLevel></Principal></Principals>
<Settings><MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy><DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries><StopIfGoingOnBatteries>false</StopIfGoingOnBatteries><ExecutionTimeLimit>PT0S</ExecutionTimeLimit><Priority>5</Priority></Settings>
<Actions Context="user"><Exec><Command>` + escape(program) + `</Command><Arguments>--quiet</Arguments></Exec></Actions>
</Task>`
}

// unicode is text in the only form that schtasks reads.
func unicode(text string) []byte {
	b := []byte{0xFF, 0xFE}
	for _, c := range utf16.Encode([]rune(text)) {
		b = append(b, byte(c), byte(c>>8))
	}
	return b
}
