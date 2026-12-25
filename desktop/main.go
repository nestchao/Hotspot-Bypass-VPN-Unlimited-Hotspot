// Command desktop is the laptop app: it shows the connection to the phone and passes on
// what the user wants. The page in frontend/ only draws the State it is given.
package main

import (
	"context"
	"embed"
	"flag"
	"io"
	"io/fs"
	"log"
	"os"
	"path/filepath"
	"sync/atomic"

	"github.com/wailsapp/wails/v2"
	"github.com/wailsapp/wails/v2/pkg/options"
	"github.com/wailsapp/wails/v2/pkg/options/assetserver"
	"github.com/wailsapp/wails/v2/pkg/options/linux"
	"github.com/wailsapp/wails/v2/pkg/options/windows"
	"github.com/wailsapp/wails/v2/pkg/runtime"
)

//go:embed frontend
var files embed.FS

// App is what the page can call. Every change comes back as a "state" event.
type App struct {
	Backend
	ctx     context.Context
	online  chan struct{} // gets a value when the phone's internet can be used
	closing atomic.Bool
	closed  atomic.Bool
}

func (a *App) start(ctx context.Context) {
	a.ctx = ctx
	last := Idle
	a.Watch(func(s State) {
		runtime.EventsEmit(ctx, "state", s)
		if s.Stage == Connected && last != Connected {
			select {
			case a.online <- struct{}{}:
			default:
			}
		}
		last = s.Stage
	})
	if version != "" && version != "0.0.0" && !a.State().Test {
		go lookForUpdates(ctx, a.online, func(ctx context.Context) (string, error) { return newest(ctx, releases) }, a.Newer)
	}
}

// Download opens the page with the newest version in the user's browser.
func (a *App) Download() {
	if a.State().Test {
		return
	}
	if openPage(downloads) != nil {
		runtime.BrowserOpenURL(a.ctx, downloads)
	}
}

// SetSettings also gives the window frame the chosen colours.
func (a *App) SetSettings(s Settings) {
	a.Backend.SetSettings(s)
	switch a.State().Settings.Theme {
	case "light":
		runtime.WindowSetLightTheme(a.ctx)
	case "dark":
		runtime.WindowSetDarkTheme(a.ctx)
	default:
		runtime.WindowSetSystemDefaultTheme(a.ctx)
	}
}

// Copy puts text on the clipboard and tells if that worked.
func (a *App) Copy(text string) bool { return runtime.ClipboardSetText(a.ctx, text) == nil }

// AskForRights starts the app again as administrator, after the user agreed in Windows' question.
func (a *App) AskForRights() bool {
	if askForRights() != nil {
		return false
	}
	runtime.Quit(a.ctx)
	return true
}

// beforeClose puts this computer back as it was, which can take some seconds, and only then
// lets the window close.
func (a *App) beforeClose(ctx context.Context) (wait bool) {
	real, ok := a.Backend.(io.Closer)
	if !ok || a.closed.Load() {
		return false
	}
	if a.closing.Swap(true) {
		return true
	}
	go func() {
		runtime.WindowHide(ctx)
		if real.Close() != nil { // sharing is still on; the page shows why
			a.closing.Store(false)
			runtime.WindowShow(ctx)
			runtime.EventsEmit(ctx, "stuck")
			return
		}
		a.closed.Store(true)
		runtime.Quit(ctx)
	}()
	return true
}

// browserFiles is where Windows keeps the page's cache.
func browserFiles() string {
	folder, err := os.UserCacheDir()
	if err != nil {
		return "" // the library picks a folder
	}
	return filepath.Join(folder, title, "Window")
}

func main() {
	cleanUp()
	page, err := fs.Sub(files, "frontend")
	if err != nil {
		log.Fatal(err)
	}
	test := flag.Bool("test", false, "show made-up data and change nothing on this computer")
	quiet := flag.Bool("quiet", false, "start minimised")
	pid := flag.Int("wait", 0, "wait for this process to end first")
	flag.Parse()
	if *pid != 0 {
		waitFor(*pid)
	}
	app := &App{online: make(chan struct{}, 1)}
	switch {
	case *test:
		app.Backend = NewDemo()
	case !hasRights() && *pid == 0 && askForRights() == nil:
		return // it goes on in the new process
	default: // without the rights the window can still tell what is missing
		app.Backend = NewReal(realParts())
	}
	lock := "io.github.nestchao.hotspotbypassvpn.desktop"
	if *test {
		lock += ".test" // can be open next to the real one
	}
	look := options.Normal
	if *quiet {
		look = options.Minimised
	}
	err = wails.Run(&options.App{
		Title: title, Width: 1016, Height: 700, MinWidth: 860, MinHeight: 600,
		AssetServer:      &assetserver.Options{Assets: page},
		BackgroundColour: options.NewRGB(0xF2, 0xF5, 0xFA),
		OnStartup:        app.start,
		OnBeforeClose:    app.beforeClose,
		WindowStartState: look,
		Bind:             []any{app},
		SingleInstanceLock: &options.SingleInstanceLock{
			UniqueId: lock,
			OnSecondInstanceLaunch: func(options.SecondInstanceData) {
				runtime.WindowUnminimise(app.ctx)
				runtime.Show(app.ctx)
			},
		},
		Linux:   &linux.Options{ProgramName: "hotspot-bypass"},
		Windows: &windows.Options{Theme: windows.SystemDefault, DisablePinchZoom: true, WebviewUserDataPath: browserFiles()},
	})
	if err != nil {
		log.Fatal(err)
	}
}
