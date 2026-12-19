# Privacy

Smart Album is developed by Chandramohan (ChanduLabs).

Smart Album is designed so that your photos and everything derived from them stay on your device.

- **No account, no analytics, no ads, no crash reporting, no tracking.**
- **Photos and videos are read in place** from your gallery. They are never uploaded or copied elsewhere by the app.
- **Analysis results** (tags, text found, face data, albums, names you type) are stored only in the app's private database on your phone.
- **Network use:** the app asks for the INTERNET permission for two reasons only: to download its AI model files once on first run
  from huggingface.co, and to check GitHub's public release list for a newer version (at most once a day; you can switch this off in the Library tab under Updates).
  No photos, personal data or identifiers are sent in either request. If the models are bundled in your build and the update check is off, the app never uses the network.
- **Permissions:** Photos and videos (to show and analyse them), Media location (to read the GPS position stored in your photos).
- **Locked folder:** protected by a PIN you choose, stored only as a hash on the device.
- **Deleting data:** uninstalling the app or clearing its storage removes all derived data. Your original photos are untouched
  (except those you choose to delete from within the app, which Android asks you to confirm).

Third-party libraries bundled in the app (Google ML Kit, ONNX Runtime) run on-device. ML Kit models are bundled, so no model download or data transfer to Google occurs.
