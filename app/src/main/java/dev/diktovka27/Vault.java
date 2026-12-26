package dev.diktovka27;

import android.content.*;
import android.security.keystore.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.security.*;
import java.util.*;
import org.json.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static dev.diktovka27.Protocol.*;

/** All account identities and tokens live in one atomic AES-GCM envelope. */
final class Vault {
    private static final String ALIAS="dev.diktovka27.credentials.1";
    private static SecretKey key(boolean create) throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        Key k=ks.getKey(ALIAS,null);
        if(k!=null)return (SecretKey)k;
        if(!create)throw new Problem("Ключ Android недоступен. Разблокируйте устройство и повторите попытку.");
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return g.generateKey();
    }
    private final SharedPreferences prefs;
    final JSONObject root, users;
    Vault(Context context) throws Exception {
        prefs=context.getSharedPreferences("private",Context.MODE_PRIVATE);
        String raw=prefs.getString("credentials",null);
        if(raw==null){
            root=new JSONObject().put("host","urn:uuid:"+UUID.randomUUID()).put("accounts",new JSONObject());
            save();
        }else{
            String[] parts=raw.split("\\.");
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,un64(parts[0])));
            root=new JSONObject(new String(cipher.doFinal(un64(parts[1])),UTF_8));
        }
        users=root.getJSONObject("accounts");
    }
    void save() throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        String raw=b64(cipher.getIV())+"."+b64(cipher.doFinal(root.toString().getBytes(UTF_8)));
        if(!prefs.edit().putString("credentials",raw).commit())throw new Problem("Не удалось сохранить вход на устройстве.");
    }
    String current(){return root.optString("active","");}
    JSONObject selected(){return users.optJSONObject(current());}
    static boolean signed(JSONObject p){return p!=null && !p.optString("access_token").isEmpty() && permitted(p.optString("scope"));}
}
