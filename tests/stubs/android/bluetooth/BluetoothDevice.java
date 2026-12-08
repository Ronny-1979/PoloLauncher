package android.bluetooth;
import java.util.UUID;
import java.io.IOException;
public class BluetoothDevice {
    public static final int BOND_BONDED = 12;
    public int getBondState(){return BOND_BONDED;}
    public BluetoothSocket createRfcommSocketToServiceRecord(UUID uuid)throws IOException{return new BluetoothSocket();}
    public BluetoothSocket createRfcommSocket(int channel)throws IOException{return new BluetoothSocket();}
}
