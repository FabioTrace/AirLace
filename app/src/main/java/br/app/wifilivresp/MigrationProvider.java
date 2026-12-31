package br.app.wifilivresp;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Write-only, shell-only import into an open transfer screen. No file on disk. */
public final class MigrationProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        String path=uri.getPath();
        MigrationActivity target=MigrationActivity.current.get();
        if(Binder.getCallingUid()!=2000 || !"w".equals(mode) || target==null ||
                !("/settings".equals(path)||"/links".equals(path)))
            throw new FileNotFoundException("Transfer unavailable");
        try {
            ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
            new Thread(()->target.receive(path,pipe[0]),"settings-transfer").start();
            return pipe[1];
        }catch(IOException error){throw new FileNotFoundException("Transfer failed");}
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){return null;}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
