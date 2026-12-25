# Hotspot Bypass VPN: how to use it

You need one phone with mobile data. It shares its internet with your other phone, tablet or laptop.

- [Connect another phone](#connect-another-phone) ([video, 38 seconds](website/public/howto/phone-en.mp4))
- [Connect a laptop](#connect-a-laptop) ([video, 37 seconds](website/public/howto/laptop-en.mp4))
- [If something goes wrong](#if-something-goes-wrong)

The same guide is inside the apps. On the phone, tap **WATCH HOW IT WORKS**. On the laptop, click **How it works**.

## Connect another phone

**1. Start sharing**  
On the phone with mobile data, open the app, stay on **Share (Host)** and tap **START SERVICE**. The first time, Android asks a few questions: tap **Allow**, then tap **START SERVICE** again.

![Step 1: Start sharing](website/public/howto/phone-en-1.webp)

**2. Find the Wi-Fi name and password**  
They appear on the same screen. Your password will be different from the one in the picture.

![Step 2: Find the Wi-Fi name and password](website/public/howto/phone-en-2.webp)

**3. Join that Wi-Fi on phone 2**  
Tap **Show QR code** on phone 1 and scan it with phone 2's camera. Or pick `DIRECT-HotspotBypass` in Wi-Fi settings and type the password. "No internet access" is normal here. If Android asks, stay connected.

![Step 3: Join that Wi-Fi on phone 2](website/public/howto/phone-en-3.webp)

**4. Tap START VPN on phone 2**  
Open the same app, go to **Connect (Client)** and tap **START VPN**. The address (`192.168.49.1`, port `8080`) is already filled in.

![Step 4: Tap START VPN on phone 2](website/public/howto/phone-en-4.webp)

**5. Tap OK**  
Android asks this only the first time.

![Step 5: Tap OK](website/public/howto/phone-en-5.webp)

**6. Phone 2 is online**  
Keep phone 1 sharing while you use it.

![Step 6: Phone 2 is online](website/public/howto/phone-en-6.webp)

## Connect a laptop

**1. Start sharing**  
On the phone with mobile data, open the app, stay on **Share (Host)** and tap **START SERVICE**. The first time, Android asks a few questions: tap **Allow**, then tap **START SERVICE** again.

![Step 1: Start sharing](website/public/howto/laptop-en-1.webp)

**2. Find the Wi-Fi name and password**  
They appear on the same screen. Your password will be different from the one in the picture.

![Step 2: Find the Wi-Fi name and password](website/public/howto/laptop-en-2.webp)

**3. Open the laptop app**  
Open **Hotspot Bypass VPN**. When Windows asks, click **Yes**: it needs this to set up the VPN.

![Step 3: Open the laptop app](website/public/howto/laptop-en-3.webp)

**4. Type the Wi-Fi name and password**  
Copy them from the phone. You only do this the first time: the laptop remembers them.

![Step 4: Type the Wi-Fi name and password](website/public/howto/laptop-en-4.webp)

**5. Click Connect**  
The app joins the phone's Wi-Fi and starts the VPN by itself. It takes a few seconds.

![Step 5: Click Connect](website/public/howto/laptop-en-5.webp)

**6. The laptop is online**  
Keep the phone sharing while you use it.

![Step 6: The laptop is online](website/public/howto/laptop-en-6.webp)

## If something goes wrong

| Problem | What to do |
|---|---|
| The other device can't see the Wi-Fi | On phone 1, turn Wi-Fi off and on, then tap **START SERVICE** again. Keep the devices close together. |
| The Wi-Fi password is refused | Copy it again from phone 1. Each phone has its own password. |
| Connected, but nothing loads | Check that phone 1 is still sharing. On an Android client, set **Private DNS** to **Off** or **Automatic**. |
| The VPN stops during a game | On Xiaomi, Redmi and POCO, turn on **Autostart** for this app. On other phones, let it run without battery limits. |
| Games feel slow | Choose **5 GHz** on phone 1 and keep the devices close together. |

Shared internet still uses phone 1's mobile data, and sharing uses its battery. Keep it charging if you can.
