// Command resources gives the Windows program its icon, version and settings, as .syso
// files that "go build" picks up. build.sh runs it.
package main

import (
	"bytes"
	_ "embed"
	"image"
	"image/png"
	"log"
	"os"

	"github.com/nfnt/resize"
	"github.com/tc-hib/winres"
	"github.com/tc-hib/winres/version"
)

// The app's logo, the same as on Android, with round corners.
//
//go:embed logo.png
var logo []byte

// The same with less space around it and a bit brighter, so that it stays clear when it is tiny.
//
//go:embed logo-small.png
var logoSmall []byte

func main() {
	log.SetFlags(0)
	if len(os.Args) != 2 {
		log.Fatal("usage: resources <version, like 7.0.0>")
	}
	var pictures []image.Image
	for _, size := range []uint{16, 20, 24, 32, 48, 64, 256} {
		file := logo
		if size <= 32 {
			file = logoSmall
		}
		picture, err := png.Decode(bytes.NewReader(file))
		check(err)
		pictures = append(pictures, resize.Resize(size, size, picture, resize.Lanczos3))
	}
	tile, err := winres.NewIconFromImages(pictures)
	check(err)
	picture, err := os.Create("build/icon.ico") // for the installer
	check(err)
	check(tile.SaveICO(picture))
	check(picture.Close())
	var rs winres.ResourceSet
	check(rs.SetIcon(winres.ID(3), tile)) // the window library looks for number 3
	rs.SetManifest(winres.AppManifest{
		Description: "Hotspot Bypass VPN", ExecutionLevel: winres.AsInvoker, DPIAwareness: winres.DPIPerMonitorV2,
		UseCommonControlsV6: true, Compatibility: winres.Win10AndAbove,
	})
	var info version.Info
	info.SetFileVersion(os.Args[1])
	info.SetProductVersion(os.Args[1])
	for key, value := range map[string]string{
		version.ProductName: "Hotspot Bypass VPN", version.FileDescription: "Hotspot Bypass VPN",
		version.ProductVersion: os.Args[1], version.FileVersion: os.Args[1],
		version.CompanyName: "nestchao", version.LegalCopyright: "© 2026 nestchao, MIT License",
		version.OriginalFilename: "Hotspot Bypass VPN.exe", version.InternalName: "Hotspot Bypass VPN",
		version.Comments: "https://github.com/nestchao/Hotspot-Bypass-VPN-Unlimited-Hotspot",
	} {
		check(info.Set(version.LangDefault, key, value))
	}
	rs.SetVersionInfo(info)
	for name, arch := range map[string]winres.Arch{"amd64": winres.ArchAMD64, "arm64": winres.ArchARM64} {
		f, err := os.Create("resources_windows_" + name + ".syso")
		check(err)
		check(rs.WriteObject(f, arch))
		check(f.Close())
	}
}

func check(err error) {
	if err != nil {
		log.Fatal(err)
	}
}
